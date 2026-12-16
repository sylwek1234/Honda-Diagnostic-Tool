"""ROM read/backup over K-Line (Keihin PEP/SPC family).

Protocol verified against HondaECU (GPL-3.0, HondaECU.py):

  1. wake-up + enter diagnostic mode (72 ... 00 F0) - same session as live data
  2. security access (two parts, ASCII "Hello" + "HowAreYou"):
         27 0A E0 48 65 6C 6C 6F 48 6F ..   ("HelloHo")
         27 0A E0 77 41 72 65 59 6F 75 ..   ("wAreYou")
  3. flash read loop, 8 bytes per request:
         request:  82 82 00  [A2, A0, A1, 08]
                   (A = 24-bit address, unusual byte order: high, low, mid)
         response: 02 02 00  LEN  <payload>  CKSUM   (no data echo)
  4. ROM checksum: the byte stored at `checksum_address` (0x7FFF8 for 512 kB)
     must equal checksum_honda() over all the other bytes.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import os
import struct
import time
from pathlib import Path

from .exceptions import KLineError, MaxRetriesError
from .frames import checksum_carry, checksum_honda

FLASH_READ_TYPE = bytes([0x82, 0x82, 0x00])
SECURITY_TYPE = bytes([0x27])
SECURITY_KEYS = (
    bytes([0xE0]) + b"HelloHo",
    bytes([0xE0]) + b"wAreYou",
)

WRITE_INIT_TYPE = bytes([0x7D])
RECOVER_INIT_TYPE = bytes([0x7B])
WRITE_TYPE = bytes([0x7E])

CHECKSUM_ADDRESSES = {256: 0x3FFF8, 512: 0x7FFF8, 1024: 0xFFFF8}
MIN_FLASH_VOLTAGE = 12.5


def validate_rom_checksum(data: bytes, checksum_address: int) -> tuple[int, int, bool]:
    """Return (stored, computed, ok) for a full ROM image."""
    stored = data[checksum_address]
    computed = checksum_honda(data[:checksum_address] + data[checksum_address + 1 :])
    return stored, computed, stored == computed


def find_valid_backup(backups_dir: str, rom_size_kb: int = 512) -> str | None:
    """Return the first *.bin in backups_dir that passes checksum validation."""
    rom_size = rom_size_kb * 1024
    checksum_address = CHECKSUM_ADDRESSES.get(rom_size_kb, rom_size - 8)
    directory = Path(backups_dir)
    if not directory.is_dir():
        return None
    for path in sorted(directory.glob("*.bin")):
        try:
            image = path.read_bytes()
        except OSError:
            continue
        if len(image) == rom_size:
            _stored, _computed, ok = validate_rom_checksum(image, checksum_address)
            if ok:
                return str(path)
    return None


def probe_flash_access(ecu, log):
    """Fire every candidate flash-access command and log each answer.

    Garage 13.12: the real 38770-MJM stays SILENT to `27 E0` (security) and
    `82 82 00` (flash read) inside an ongoing session, while wake/init/tables
    answer fine. HondaECU/eculib reference shows flash reads use chunk=12
    (adaptive to 1), EEPROM probe is `82 82 10`, flash count is `7D 01 01 03`
    (sent in the NORMAL session!) and password timing is right after a fresh
    wake. This probe maps what THIS firmware answers - read-only, harmless.
    Returns list of (label, answered, raw_hex).
    """
    from .exceptions import KLineError, MaxRetriesError

    link = ecu.link
    results = []

    def try_cmd(label, mtype, data, retries=1, timeout=0.6):
        try:
            r = link.send_request(mtype, data, retries=retries, timeout=timeout)
            hexs = r.raw.hex(" ").upper()
            log(f"PROBE {label}: ODPOWIEDZ {hexs}")
            results.append((label, True, hexs))
            return r
        except MaxRetriesError:
            log(f"PROBE {label}: brak odpowiedzi")
            results.append((label, False, ""))
            return None

    ecu.ensure_awake()
    # 1. flash count - HondaECU sends this in the NORMAL session (idle task)
    try_cmd("7D 01 01 03 (flash count)", WRITE_INIT_TYPE, bytes([0x01, 0x01, 0x03]))
    # 2. EEPROM word 0 - the SECURE probe in the eculib reference
    try_cmd("82 82 10 00 (EEPROM word 0)", bytes([0x82, 0x82, 0x10]), bytes([0x00]))
    # 3. flash read with the REFERENCE chunk size 12 and 1
    try_cmd("82 82 00 [0,0,0,12] (flash 12B)", FLASH_READ_TYPE,
            bytes([0x00, 0x00, 0x00, 0x0C]))
    try_cmd("82 82 00 [0,0,0,1] (flash 1B)", FLASH_READ_TYPE,
            bytes([0x00, 0x00, 0x00, 0x01]))
    # 4. fresh DOUBLE init (reference does init twice) then security + read
    link.transport.wake_pulse()
    if ecu.wake_and_init():
        log("PROBE: świeże wake+init OK")
        try_cmd("27 0B E0 HelloHo (po świeżym init)", SECURITY_TYPE, SECURITY_KEYS[0])
        try_cmd("82 82 00 [0,0,0,12] (po security)", FLASH_READ_TYPE,
                bytes([0x00, 0x00, 0x00, 0x0C]))
    else:
        log("PROBE: świeże wake+init NIEUDANE")
        results.append(("fresh-init", False, ""))

    # 5. STAGE 2: sesja programowania 7D (handshake init_write) - BEZ komend
    #    erase (7E 01 02/03/0B/0E/04 = destrukcyjne, tu NIE występują).
    #    Garage 13.12: `7D 01 01 03` ODPOWIA w normalnej sesji - kanał 7D żyje.
    #    Hipoteza: odczyt 82 wymaga wcześniejszej sesji 7D ("PGM-FI").
    log("PROBE stage2: sesja programowania 7D (bez erase)")
    for label, data in (
        ("7D 01 01 02", bytes([0x01, 0x01, 0x02])),
        ("7D 01 01 03", bytes([0x01, 0x01, 0x03])),
        ("7D 01 02 PGM", bytes([0x01, 0x02]) + b"PGM"),
        ("7D 01 03 -FI", bytes([0x01, 0x03]) + b"-FI"),
    ):
        try_cmd(label, WRITE_INIT_TYPE, data)
    # status sesji zapisu (read-only poll)
    try_cmd("7E 01 01 00 (write status)", WRITE_TYPE, bytes([0x01, 0x01, 0x00]))
    # 82 od razu po wejsciu w sesje (security moze nie byc potrzebne)
    try_cmd("82 82 00 [0,0,0,12] (w sesji 7D)", FLASH_READ_TYPE,
            bytes([0x00, 0x00, 0x00, 0x0C]))
    # security wewnatrz sesji 7D, potem znowu 82
    try_cmd("27 0B E0 HelloHo (w sesji 7D)", SECURITY_TYPE, SECURITY_KEYS[0])
    try_cmd("82 82 00 [0,0,0,12] (po security w 7D)", FLASH_READ_TYPE,
            bytes([0x00, 0x00, 0x00, 0x0C]))
    # wyjscie z sesji programowania: break wake przywraca tryb normalny
    link.transport.wake_pulse()
    if ecu.wake_and_init():
        log("PROBE: wyjscie z sesji 7D (fresh wake+init) OK")
    return results


class HondaFlasher:
    """ROM-level operations on top of an initialised HondaECU session."""

    def __init__(self, ecu):
        self.ecu = ecu  # core.protocol.HondaECU (initialised session)

    def security_access(self) -> bool:
        """Unlock flash reading with the well-known Keihin diagnostic key.

        Non-fatal: some ECUs may stay silent here while flash reads still
        work. Returns True when both key parts got a valid frame.
        """
        ok = True
        for key in SECURITY_KEYS:
            try:
                self.ecu.link.send_request(SECURITY_TYPE, key, retries=1, timeout=0.6)
            except MaxRetriesError:
                ok = False
        self.ecu.last_activity = time.monotonic()
        return ok

    def _detect_rom_size(self, candidates: tuple[int, ...] = (1024, 512, 256)) -> int:
        """Probe candidate ROM ends (HondaECU method): the ECU answers reads
        inside its flash and stays silent past the end. Returns bytes, 0 = unknown.

        Probing the largest size first: the first candidate whose last-8-bytes
        block answers IS the ROM size (Honda family: 256/512/1024 kB).
        """
        for kb in candidates:
            addr = kb * 1024 - 8  # == CHECKSUM_ADDRESSES[kb] for the family sizes
            data = bytes([(addr >> 16) & 0xFF])
            data += struct.pack("<H", addr & 0xFFFF)
            data += bytes([8])
            try:
                result = self.ecu.link.send_request(
                    FLASH_READ_TYPE, data, retries=1, timeout=1.0
                )
            except KLineError:
                continue  # silence past the end -> try the next smaller size
            if len(result.rdata) >= 8:
                return kb * 1024
        return 0

    def read_flash(
        self,
        out_path: str,
        rom_size_kb: int = 512,
        progress_cb=None,
        chunk: int = 8,
        retries: int = 3,
        start_offset: int = 0,
        with_security: bool = True,
        auto_size: bool = False,
    ) -> dict:
        """Dump the ECU ROM to `out_path`.

        progress_cb(done_bytes, total_bytes) -> bool  (return True to abort;
        the file keeps everything read so far and read_flash can be resumed
        later with start_offset).
        """
        # auto_size: czytaj do momentu, gdy ECU przestaje odpowiadac —
        # wykryty rozmiar = ostatni poprawnie odczytany bajt (metoda HondaECU)
        auto_size = auto_size or rom_size_kb == 0
        rom_size = (rom_size_kb * 1024) if rom_size_kb else 1048576  # sufit 1 MB
        checksum_address = CHECKSUM_ADDRESSES.get(rom_size_kb, rom_size - 8)
        self.ecu.ensure_awake()
        sec_ok = False
        if with_security:
            sec_ok = self.security_access()
            if not sec_ok:
                # garage 13.12: silent inside an ongoing session - one fresh-init retry
                if self.ecu.wake_and_init():
                    sec_ok = self.security_access()

        detected_kb = 0
        if auto_size:
            # sonda przed odczytem: pierwsza pozytywna odpowiedz = rozmiar ROM
            # (pasek postepu i ETA liczone od pierwszej próbki)
            detected = self._detect_rom_size()
            if detected:
                rom_size = detected
                detected_kb = detected // 1024
                checksum_address = CHECKSUM_ADDRESSES.get(detected_kb, rom_size - 8)
        started = time.monotonic()
        aborted = False
        recovered = False  # one in-place session recovery per dump
        addr = start_offset
        # resume: dopisz do czesciowego pliku (start_offset > 0)
        with open(out_path, "r+b" if start_offset else "wb") as fbin:
            if start_offset:
                fbin.seek(start_offset)
            while addr < rom_size and not aborted:
                chunk_now = min(chunk, rom_size - addr)  # clamp: never read past the ROM end
                data = bytes([(addr >> 16) & 0xFF])
                data += struct.pack("<H", addr & 0xFFFF)
                data += bytes([chunk_now])
                try:
                    result = self.ecu.link.send_request(
                        FLASH_READ_TYPE, data, retries=retries, timeout=1.0
                    )
                except MaxRetriesError as exc:
                    # one in-place recovery: fresh session, then retry
                    # THIS block (ECU may drop the session after a silent
                    # security attempt; a re-init may also unlock reads)
                    if not recovered:
                        try:
                            woke = self.ecu.wake_and_init()
                        except Exception:
                            woke = False  # ECU moze juz nie odpowiadac (koniec ROM)
                        if woke:
                            recovered = True
                            try:
                                sec_ok = self.security_access() or sec_ok
                            except Exception:
                                pass
                            continue
                    if auto_size:
                        break  # ECU przestal odpowiadac — wykryto koniec ROM
                    raise OSError(
                        f"flash read @0x{addr:06X}: brak odpowiedzi ECU "
                        f"(security access {'OK' if sec_ok else 'CICHO - brak odp.'}): {exc}"
                    ) from exc
                raw = result.rdata  # may include request-data echo or not
                if len(raw) < chunk_now:
                    # adaptive chunk (HondaECU reference: 12 -> 1): retry the
                    # SAME address with a smaller chunk instead of aborting
                    if chunk_now > 1:
                        chunk = chunk_now - 1
                        continue
                    if auto_size:
                        break  # ECU przestal odpowiadac — wykryto koniec ROM
                    raise OSError(
                        f"flash read @0x{addr:06X}: ECU przesłał {len(raw)} B zamiast >= {chunk_now} B; "
                        f"raw={result.raw.hex(' ').upper()}"
                    )
                payload = raw[-chunk_now:]  # tolerant to echo/no-echo conventions
                fbin.write(payload)
                self.ecu.last_activity = time.monotonic()
                addr += chunk_now
                if progress_cb is not None and progress_cb(addr, rom_size):
                    aborted = True
        seconds = time.monotonic() - started

        report = {
            "path": out_path,
            "bytes": addr - start_offset,
            "total": rom_size,
            "detected_kb": detected_kb,
            "seconds": round(seconds, 1),
            "aborted": aborted,
            "checksum_stored": None,
            "checksum_computed": None,
            "checksum_ok": None,
        }
        # walidacja checksumy: ostatnie 8 bajtow odczytanego obrazu
        # (generyczna — dziala dla 256/512/1024 kB i wykrytego rozmiaru)
        if not aborted and addr >= 512:
            with open(out_path, "rb") as fbin:
                image = fbin.read(addr)
            if len(image) == addr:
                stored, computed, ok = validate_rom_checksum(image, addr - 8)
                report["checksum_stored"] = stored
                report["checksum_computed"] = computed
                report["checksum_ok"] = ok
        return report

    # -- WRITE path (port of HondaECU GPL write/recover) -------------------

    def do_init_write(self) -> None:
        """Enter the flash-write session (seed/key handshake, 'PGM-FI')."""
        link = self.ecu.link
        link.send_request(WRITE_INIT_TYPE, bytes([0x01, 0x01, 0x02]), retries=3, timeout=2.0)
        link.send_request(WRITE_INIT_TYPE, bytes([0x01, 0x01, 0x03]), retries=3, timeout=2.0)
        link.send_request(
            WRITE_INIT_TYPE, bytes([0x01, 0x02, 0x50, 0x47, 0x4D]), retries=3, timeout=2.0
        )  # "PGM"
        link.send_request(
            WRITE_INIT_TYPE, bytes([0x01, 0x03, 0x2D, 0x46, 0x49]), retries=3, timeout=2.0
        )  # "-FI"
        self.ecu.last_activity = time.monotonic()

    def do_init_recover(self) -> None:
        """Enter the recovery session (for ECUs stuck after a failed write)."""
        link = self.ecu.link
        link.send_request(RECOVER_INIT_TYPE, bytes([0x00, 0x01, 0x02]), retries=3, timeout=2.0)
        link.send_request(RECOVER_INIT_TYPE, bytes([0x00, 0x01, 0x03]), retries=3, timeout=2.0)
        link.send_request(
            RECOVER_INIT_TYPE, bytes([0x00, 0x02, 0x76, 0x03, 0x17]), retries=3, timeout=2.0
        )
        link.send_request(
            RECOVER_INIT_TYPE, bytes([0x00, 0x03, 0x75, 0x05, 0x13]), retries=3, timeout=2.0
        )
        self.ecu.last_activity = time.monotonic()

    def do_erase(self, progress_cb=None, wait_seconds: float = 12.0) -> None:
        """Erase sequence - includes the mandatory wait and status polling."""
        link = self.ecu.link

        def step(data: bytes) -> None:
            link.send_request(WRITE_TYPE, data, retries=3, timeout=2.0)
            self.ecu.last_activity = time.monotonic()

        step(bytes([0x01, 0x01, 0x00]))
        if progress_cb:
            progress_cb(f"erase: waiting {wait_seconds:.0f} s...", -1)
        time.sleep(wait_seconds)
        step(bytes([0x01, 0x02]))
        step(bytes([0x01, 0x03, 0x00, 0x00]))
        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x0B, 0x00, 0x00, 0x00, 0xFF, 0xFF, 0xFF]))  # password
        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x0E, 0x01, 0x90]))
        step(bytes([0x01, 0x01, 0x01]))
        step(bytes([0x01, 0x04, 0xFF]))
        step(bytes([0x01, 0x01, 0x00]))
        if progress_cb:
            progress_cb("erase: waiting for confirmation...", -1)
        while True:
            r = link.send_request(WRITE_TYPE, bytes([0x01, 0x05]), retries=3, timeout=2.0)
            if len(r.rdata) > 1 and r.rdata[1] == 0x00:
                break
        step(bytes([0x01, 0x01, 0x00]))

    def _write_blocks(self, image: bytes, progress_cb=None, start_block: int = 0) -> None:
        """Write ROM in 128-byte blocks (HondaECU do_write_flash)."""
        link = self.ecu.link
        n_blocks = len(image) // 128
        for i in range(start_block, n_blocks):
            start_word = struct.pack(">H", 8 * i)
            end_word = struct.pack(">H", 8 * (i + 1)) if i + 1 < n_blocks else struct.pack(">H", 0)
            chunk = image[i * 128 : (i + 1) * 128]
            x = start_word + chunk + end_word
            payload = bytes([0x01, 0x06]) + x + bytes([checksum_carry(x), checksum_honda(x)])
            result = link.send_request(WRITE_TYPE, payload, retries=3, timeout=2.0)
            if result.raw[1] != 5:
                raise OSError(
                    f"flash write block {i}/{n_blocks}: ECU odrzucil blok "
                    f"(LEN={result.raw[1]}) raw={result.raw.hex(' ').upper()}"
                )
            self.ecu.last_activity = time.monotonic()
            if i % 2 == 0:
                link.send_request(WRITE_TYPE, bytes([0x01, 0x08]), retries=2, timeout=2.0)
            if progress_cb:
                progress_cb(i + 1, n_blocks)

    def do_post_write(self) -> None:
        """Finalisation sequence after the last block."""
        link = self.ecu.link

        def step(data: bytes) -> None:
            link.send_request(WRITE_TYPE, data, retries=3, timeout=2.0)
            self.ecu.last_activity = time.monotonic()

        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x09]))
        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x0A]))
        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x0C]))
        step(bytes([0x01, 0x01, 0x00]))
        step(bytes([0x01, 0x0D]))
        step(bytes([0x01, 0x01, 0x00]))

    def write_flash(
        self,
        bin_path: str,
        rom_size_kb: int = 512,
        fix_checksum: bool = False,
        progress_cb=None,
        erase_wait: float = 12.0,
        recover_init: bool = False,
    ) -> dict:
        """Flash `bin_path` into the ECU.

        progress_cb(stage: str, done: int, total: int) -> bool (True = abort;
        abort is honoured only BEFORE erase - once erase starts the write
        must complete, a half-written ECU is worse than a long wait).

        Safety gates live in the caller (backup exists, voltage, confirmations).
        """
        rom_size = rom_size_kb * 1024
        checksum_address = CHECKSUM_ADDRESSES.get(rom_size_kb, rom_size - 8)
        image = Path(bin_path).read_bytes()
        if len(image) != rom_size:
            raise OSError(
                f"plik {bin_path} ma {len(image)} B, oczekiwano {rom_size} B ({rom_size_kb} kB)"
            )
        stored, computed, ok = validate_rom_checksum(image, checksum_address)
        if not ok:
            if not fix_checksum:
                raise OSError(
                    f"checksuma pliku niezgodna (zapisana 0x{stored:02X}, wyliczona "
                    f"0x{computed:02X}) - wlacz 'fix checksum' albo popraw plik"
                )
            fixed = bytearray(image)
            fixed[checksum_address] = checksum_honda(
                bytes(image[:checksum_address]) + bytes(image[checksum_address + 1 :])
            )
            image = bytes(fixed)

        self.ecu.ensure_awake()
        if not recover_init:
            self.security_access()
        started = time.monotonic()

        if progress_cb:
            progress_cb("init write", 0, 1)
        if recover_init:
            # recovery door: 7B handshake + diag 0xF1 + recover security
            self.do_init_recover()
            self.ecu.link.send_request(
                bytes([0x72]), bytes([0x00, 0xF1]), retries=3, timeout=2.0
            )
            self.ecu.link.send_request(
                bytes([0x27]), bytes([0x00, 0x9F, 0x00]), retries=3, timeout=2.0
            )
            self.ecu.last_activity = time.monotonic()
        else:
            self.do_init_write()
        if progress_cb:
            progress_cb("erase", 0, 1)
        self.do_erase(progress_cb, wait_seconds=erase_wait)
        if progress_cb:
            progress_cb("write", 0, len(image) // 128)

        self._write_blocks(image, progress_cb)
        if progress_cb:
            progress_cb("post write", 1, 1)
        self.do_post_write()

        # lightweight verify: read back head and tail of the written image
        verify_ok = None
        try:
            head = self._read_region(0, 128)
            tail = self._read_region(rom_size - 128, 128)
            verify_ok = head == image[:128] and tail == image[-128:]
        except Exception:
            verify_ok = None  # verify failed to run - report unknown

        return {
            "path": bin_path,
            "blocks": len(image) // 128,
            "seconds": round(time.monotonic() - started, 1),
            "checksum_fixed": not ok,
            "verify": verify_ok,
        }

    def _read_region(self, addr: int, length: int) -> bytes:
        """Read `length` bytes at `addr` via the 8-byte flash read loop."""
        out = bytearray()
        while len(out) < length:
            n = min(8, length - len(out))
            a = addr + len(out)
            data = bytes([(a >> 16) & 0xFF]) + struct.pack("<H", a & 0xFFFF) + bytes([n])
            result = self.ecu.link.send_request(FLASH_READ_TYPE, data, retries=3, timeout=2.0)
            if len(result.rdata) < n:
                raise OSError(f"verify read @0x{a:06X}: {len(result.rdata)} B")
            out += result.rdata[-n:]
        return bytes(out)
