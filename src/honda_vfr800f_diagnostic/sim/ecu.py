"""Virtual Honda ECU - full protocol-level simulator for development and tests.

Mirrors the REAL 38770-MJM-D14 table inventory (verified by the table scanner
2026-12-13): 0x00 ECM ID, 0x10 live (17 B), 0x20/0x70 O2-like, 0x60 live-mirror,
0xD0/0xD1 service tables. 0x11/0x13/0x17 answer EMPTY like the real ECU.

The live table carries a realistic ride simulation: cold start, warm-up,
random ride phases (idle / pull / cruise / accel / decel) with throttle
variation, 6-gear drivetrain, injector pulse from RPM x MAP, ignition advance,
sensor voltages and battery behaviour calibrated against real garage data.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import math
import random
import struct
import time

from ..core.frames import (
    CMD_CLEAR_DTC,
    CMD_ENTER_DIAG,
    CMD_READ_RANGE,
    CMD_READ_TABLE,
    DIAG_MODE_NORMAL,
    TYPE_DIAG,
    WAKE_TYPE,
    build_request,
    checksum_honda,
    validate_frame,
)
from ..core.flash import FLASH_READ_TYPE

ASLEEP = "asleep"
PULSED = "pulsed"
INIT_PENDING = "init_pending"
AWAKE = "awake"

WAKE_REQUEST = build_request(bytes([WAKE_TYPE]), bytes([TYPE_DIAG]))
WAKE_RESPONSE = bytes([WAKE_TYPE & 0x0F, 0x04, TYPE_DIAG]) + bytes(
    [checksum_honda(bytes([WAKE_TYPE & 0x0F, 0x04, TYPE_DIAG]))]
)
INIT_REQUEST = build_request(bytes([TYPE_DIAG]), bytes([CMD_ENTER_DIAG, DIAG_MODE_NORMAL]))

# statyczne payloady odczytane z REALNEGO ECU (skan 13.12.2026)
D0_PAYLOAD = bytes.fromhex("82 00 00 00 00 00 00 00 00 00 00 00 00 9E 00 00 00 00 00 00 FE".replace(" ", ""))
D1_PAYLOAD = bytes.fromhex("82 00 07 00 00 00")
O2_PAYLOAD = bytes.fromhex("FC 80 00")  # lambda wylaczona: 4.94 V / STFT 1.0 / grzalka 0

# przelozenia biegow VFR800: km/h na 1000 obr. (6. bieg: 140 km/h @ 6000)
GEAR_RATIOS = (0.0063, 0.0092, 0.0123, 0.0158, 0.0194, 0.0233)


def _response(request_type: int, request_data: bytes, payload: bytes) -> bytes:
    """Build an ECU response frame: TYPE' LEN echo(DATA) payload CKSUM."""
    body = bytes([request_type & 0x0F])
    data = bytes(request_data) + bytes(payload)
    size = 0x02 + len(body) + len(data)
    frame = body + bytes([size]) + data
    return frame + bytes([checksum_honda(frame)])


class VirtualECU:
    def __init__(
        self,
        idle_timeout: float = 2.0,
        part_number: bytes = b"38770-MJM-J13",
        rom_size_kb: int = 512,
    ):
        self.idle_timeout = idle_timeout
        self.part_number = part_number
        self.state = ASLEEP
        # realny ECU wlasciciela (custom mapa, lambda wylaczona): brak DTC
        self.dtcs: list[int] = []
        self.engine_running = True
        self.corrupt_next = False  # test hook: flip checksum of next response
        self.alt_response_type = False  # test hook: answer everything with type 0x02
        self.silent_security = False  # test hook: ignore security frames entirely
        self._awake_since = 0.0
        self._last_activity = 0.0
        self._ride: dict | None = None
        # fake ROM: deterministic pattern + valid checksum in the last bytes
        rom_size = rom_size_kb * 1024
        self.rom = bytearray((i * 31 + 17) & 0xFF for i in range(rom_size))
        cs_addr = rom_size - 8
        pn_off = 0x8000
        if pn_off + len(part_number) <= cs_addr:  # never append beyond the image
            self.rom[pn_off : pn_off + len(part_number)] = part_number
        self.rom[cs_addr] = checksum_honda(
            bytes(self.rom[:cs_addr]) + bytes(self.rom[cs_addr + 1 :])
        )

    # -- state -------------------------------------------------------------
    def on_break(self) -> None:
        """K-line was pulled low (wake pulse)."""
        self.state = PULSED
        self._last_activity = time.monotonic()

    def _check_idle(self) -> None:
        if self.state in (INIT_PENDING, AWAKE):
            if time.monotonic() - self._last_activity > self.idle_timeout:
                self.state = ASLEEP

    def process(self, data: bytes) -> bytes:
        self._check_idle()
        if self.state == ASLEEP:
            if data == WAKE_REQUEST:
                self.state = PULSED
                self._last_activity = time.monotonic()
                return WAKE_RESPONSE
            return b""
        if self.state == PULSED:
            if data == WAKE_REQUEST:
                self.state = INIT_PENDING
                self._last_activity = time.monotonic()
                return WAKE_RESPONSE
            return b""
        if self.state == INIT_PENDING:
            if data == WAKE_REQUEST:
                self._last_activity = time.monotonic()
                return WAKE_RESPONSE
            if data == INIT_REQUEST:
                self.state = AWAKE
                self._awake_since = time.monotonic()
                self._last_activity = self._awake_since
                return _response(
                    TYPE_DIAG, bytes([CMD_ENTER_DIAG, DIAG_MODE_NORMAL]), b""
                )
            return b""
        if self.state != AWAKE:
            return b""
        if self.state != AWAKE:
            return b""
        self._last_activity = time.monotonic()
        return self._maybe_corrupt(self._dispatch(data))

    def _maybe_corrupt(self, response: bytes) -> bytes:
        if self.corrupt_next and response:
            self.corrupt_next = False
            corrupted = bytearray(response)
            corrupted[-1] ^= 0xFF
            return bytes(corrupted)
        return response

    # -- command dispatch --------------------------------------------------
    def _dispatch(self, frame: bytes) -> bytes:
        if len(frame) < 4 or not validate_frame(frame):
            return b""
        # flash read: multi-byte type "82 82 00", response carries no data echo
        if frame[:3] == FLASH_READ_TYPE:
            length = frame[3]
            data = frame[4:-1]
            if length != len(frame) or len(data) < 4:
                return b""
            addr = (data[0] << 16) | (data[2] << 8) | data[1]
            size = data[3]
            payload = bytes(self.rom[addr : addr + size])
            body = bytes([b & 0x0F for b in FLASH_READ_TYPE])
            out = body + bytes([0x02 + len(body) + len(payload)]) + payload
            return out + bytes([checksum_honda(out)])
        mtype = frame[0]
        length = frame[1]
        data = frame[2:-1]
        if length != len(frame):
            return b""

        if mtype == 0x27:  # security access
            if self.silent_security:
                return b""  # ECU ignores the key frames entirely
            resp = _response(mtype, data, b"")
            if self.alt_response_type:
                resp = bytearray(resp)
                resp[0] = 0x02  # unexpected header type - like the real ECU
                resp[-1] = checksum_honda(bytes(resp[:-1]))
                resp = bytes(resp)
            return resp

        if mtype == 0x7D:  # flash write init - accept
            return _response(mtype, data, b"")

        if mtype == 0x7E:  # flash write / erase / status family
            if len(data) >= 2 and data[0] == 0x01 and data[1] == 0x06:
                # write block: [01 06] word_hi word_lo <128B> end_hi end_lo c1 c2
                # the word address counts 16-byte units (word 8*i -> byte 128*i)
                word = (data[2] << 8) | data[3]
                addr = word * 16
                chunk = data[4:132]
                self.rom[addr : addr + len(chunk)] = chunk
                return bytes([0x0E, 0x05, 0x01, 0x00]) + bytes(
                    [checksum_honda(bytes([0x0E, 0x05, 0x01, 0x00]))]
                )
            if len(data) >= 2 and data[0] == 0x01 and data[1] == 0x05:
                # erase-done status poll: rdata[1] == 0x00 means "finished"
                return bytes([0x0E, 0x05, 0x01, 0x00]) + bytes(
                    [checksum_honda(bytes([0x0E, 0x05, 0x01, 0x00]))]
                )
            return _response(mtype, data, b"")

        if mtype != TYPE_DIAG:
            return b""
        cmd = data[0] if data else None

        if cmd == CMD_READ_TABLE and len(data) >= 2:
            table = data[1]
            payload = self._table_payload(table)
            return _response(mtype, data, payload)

        if cmd == CMD_READ_RANGE and len(data) >= 4:
            table, start, end = data[1], data[2], data[3]
            payload = self._table_payload(table)
            chunk = payload[start : end + 1]
            return _response(mtype, data, chunk)

        if cmd == CMD_CLEAR_DTC:
            self.dtcs = []
            return _response(mtype, data, b"")

        return b""

    # -- simulated data ----------------------------------------------------
    def _table_payload(self, table: int) -> bytes:
        # inwentarz tabel ZWERYFIKOWANY skanerem na realnym 38770-MJM-D14:
        # 0x00, 0x10 (live 17 B), 0x20, 0x60, 0x70, 0xD0, 0xD1
        if table == 0x00:
            # layout as observed on the real 38770-MJM (soft 01017A):
            # 01 01 7A 01 03 | dtc_count | codes (padded to 4)
            return bytes([0x01, 0x01, 0x7A, 0x01, 0x03, len(self.dtcs)]) + bytes(
                self.dtcs
            ).ljust(4, b"\x00")
        if table == 0x10 or table == 0x60:
            return self._live_payload()
        if table in (0x20, 0x70):
            return O2_PAYLOAD
        if table == 0xD0:
            return D0_PAYLOAD
        if table == 0xD1:
            return D1_PAYLOAD
        # 0x11/0x13/0x17 i nieznane -> puste (dokladnie jak realne ECU)
        return b""

    # -- ride simulation -----------------------------------------------------
    def _advance_ride(self, now: float) -> dict:
        """Realistyczny scenariusz jazdy: zimny rozruch, rozgrzanie, jazda
        z losowymi fazami (idle / przyspieszanie / cruising / hamowanie
        silnikiem), 6 biegow, gaz raz wiecej raz mniej."""
        r = self._ride
        if r is None or now - r["t"] > 5.0:
            r = self._ride = {
                "t": now, "rpm": 1180.0, "tps": 0.0, "tps_target": 0.0,
                "gear": 1, "speed": 0.0, "ect": 24.0, "iat": 21.0,
                "map": 320.0, "phase": "idle",
                "phase_end": now + random.uniform(6.0, 14.0),
            }
        dt = min(max(now - r["t"], 0.02), 0.5)
        r["t"] = now

        # ECT: zimny rozruch -> termostat ~84 C (wolniej na biegu jalowym)
        warm = 0.045 + 0.09 * (r["rpm"] / 6000.0)
        r["ect"] += (84.0 - r["ect"]) * warm * dt
        r["ect"] = min(93.0, max(15.0, r["ect"] + random.uniform(-0.05, 0.05)))
        r["iat"] = 21.0 + 2.5 * math.sin(now * 0.021)

        # fazy jazdy (losowe czasy i cele gazu)
        if now >= r["phase_end"]:
            if r["phase"] == "idle":
                nxt = ("cruise", random.uniform(6.0, 18.0))
            elif r["phase"] == "cruise":
                nxt = random.choice([
                    ("accel", random.uniform(3.0, 6.0)),
                    ("decel", random.uniform(4.0, 9.0)),
                    ("cruise", random.uniform(8.0, 20.0)),
                ])
            elif r["phase"] == "accel":
                nxt = random.choice([
                    ("cruise", random.uniform(5.0, 15.0)),
                    ("decel", random.uniform(4.0, 9.0)),
                ])
            else:  # decel
                nxt = random.choice([
                    ("idle", random.uniform(5.0, 15.0)),
                    ("cruise", random.uniform(6.0, 16.0)),
                ])
            r["phase"], r["phase_end"] = nxt[0], now + nxt[1]
            if r["phase"] == "accel":
                r["gear"] = 1 if r["speed"] < 25 else min(6, r["gear"] + 1)
            if r["phase"] in ("decel", "idle") and r["speed"] < 12:
                r["gear"] = 1

        tps_tgt = {
            "idle": 0.0,
            "decel": 0.0,
            "pull": random.uniform(12.0, 40.0),
            "cruise": random.uniform(6.0, 28.0),
            "accel": random.uniform(65.0, 100.0),
        }[r["phase"]]
        r["tps_target"] += (tps_tgt - r["tps_target"]) * min(1.0, dt * 5)
        r["tps"] = max(0.0, min(100.0, r["tps_target"] + random.uniform(-0.8, 0.8)))

        # RPM: podazanie za gazem / hamowanie silnikiem do biegu jalowego
        if r["phase"] in ("accel", "pull"):
            rpm_target = 1250 + (9400 - 1250) * (r["tps"] / 100.0) ** 0.85
        elif r["phase"] == "cruise":
            rpm_target = 1400 + 4400 * (r["tps"] / 100.0) + random.uniform(-80, 80)
        else:
            rpm_target = 1160 + random.uniform(-70, 70)
        k = min(1.0, dt * (1.4 if rpm_target > r["rpm"] else 1.1))
        r["rpm"] += (rpm_target - r["rpm"]) * k
        r["rpm"] = max(1020.0, min(9650.0, r["rpm"] + random.uniform(-30, 30)))
        # zmiana biegow przy przyspieszaniu / redukcja przy hamowaniu
        if r["rpm"] > 8300 and r["gear"] < 6 and r["phase"] == "accel":
            r["rpm"] *= GEAR_RATIOS[r["gear"] - 1] / GEAR_RATIOS[r["gear"]]
            r["gear"] += 1
        if r["phase"] in ("decel", "idle") and r["speed"] < 12 and r["gear"] > 1:
            r["gear"] = 1

        # predkosc z przelozenia biegu
        target_speed = r["rpm"] * GEAR_RATIOS[r["gear"] - 1]
        r["speed"] = max(0.0, r["speed"] + (target_speed - r["speed"]) * min(1.0, dt * 2.5))

        # MAP: podcisnienie przy zamknietej przepustnicy, ~atmosfera przy WOT
        map_target = 290 + 720 * (r["tps"] / 100.0) ** 1.15
        r["map"] += (map_target - r["map"]) * min(1.0, dt * 4)
        r["map"] = max(240.0, min(1015.0, r["map"] + random.uniform(-8, 8)))

        # wtrysk: baza + przeplyw powietrza (RPM x MAP), skalibrowane:
        # bieg jalowy ~2.7 ms, cruising 6000/450 ~5.5 ms, WOT 9000/1000 ~13 ms
        pw = 2.3 + 1.19 * (r["rpm"] * r["map"]) / 1e6
        r["pw"] = max(1.6, min(15.5, pw + random.uniform(-0.05, 0.05)))

        # zaplon: bieg jalowy ~12-15, cruising ~30-35, WOT ~8-12
        ign = 10 + 22 * (1 - r["tps"] / 100.0) * (
            0.45 + 0.55 * min(r["rpm"], 6000) / 6000
        )
        r["ign"] = max(6.0, min(42.0, ign + random.uniform(-0.6, 0.6)))

        # akumulator: alternator ~14.1 V, na biegu jalowym ~13.8
        bat = (13.8 if r["rpm"] < 2200 else 14.15) + random.uniform(-0.06, 0.06)
        if r["ect"] > 80:
            bat -= 0.1  # wentylator
        r["bat"] = bat
        return r

    def _live_payload(self) -> bytes:
        """Table 0x10 (17 bytes, the real D14 layout) - realistic ride."""
        now = time.monotonic()
        r = self._advance_ride(now)

        tps_v = 0.48 + 0.0392 * r["tps"] + random.uniform(-0.015, 0.015)
        ect_v = max(15, min(235, int(198 - 2.35 * (r["ect"] - 4))))
        iat_v = max(15, min(235, int(205 - 2.0 * (r["iat"] - 1))))
        map_v = max(10, min(250, int(r["map"] * 0.1465)))
        ign_raw = max(0, min(255, int((r["ign"] + 64) * 2)))
        inj_raw = max(0, min(65535, int(r["pw"] * 246.93)))

        values = [
            int(r["rpm"]),            # RPM (16-bit BE)
            int(tps_v * 51),          # TPS voltage raw (/255*5 V)
            int(r["tps"] * 1.6),      # throttle % raw (/1.6)
            ect_v,                    # ECT voltage raw
            int(r["ect"]) + 40,       # ECT temperature raw (-40 = degC)
            iat_v,                    # IAT voltage raw
            int(r["iat"]) + 40,       # IAT temperature raw
            map_v,                    # MAP voltage raw
            int(r["map"] / 10),       # MAP mBar raw (*10)
            0xFF, 0xFF,               # unknown (FF FF jak w realnym odczycie)
            int(r["bat"] * 10),       # battery raw (/10)
            int(r["speed"]),          # speed (km/h)
            inj_raw,                  # injector raw (/0xFFFF*265.5 ms)
            ign_raw,                  # ignition raw (-64 + /255*127.5 deg)
        ]
        return struct.pack(">H12BHB", *values)
