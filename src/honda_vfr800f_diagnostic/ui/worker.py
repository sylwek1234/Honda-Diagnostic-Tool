"""Background polling worker (QThread).

Owns the serial transport and the K-Line session; the GUI talks to it
exclusively through Qt signals, so the serial port stays single-threaded.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import os
import time
from pathlib import Path

from PySide6.QtCore import QThread, Signal

from .. import i18n
from ..core.exceptions import MaxRetriesError
from ..core.link import KLineLink
from ..core.protocol import HondaECU

tr = i18n.tr


class EcuWorker(QThread):
    liveUpdated = Signal(dict)       # decoded live values (see protocol.decode)
    frameLogged = Signal(str, str)   # direction ("tx"/"rx"), hex string
    stateChanged = Signal(str)       # connection status text
    dtcUpdated = Signal(object)      # list[int]
    dtcCleared = Signal()
    messageLogged = Signal(str)
    romProgress = Signal(int, int, int, int)  # percent, done, total, eta seconds
    romFinished = Signal(str)        # summary line
    flashProgress = Signal(str, int)  # (stage, 0-100 %)
    flashFinished = Signal(str)      # summary line
    scanProgress = Signal(int)       # 0-100 %
    scanFinished = Signal(str)       # summary line
    probeFinished = Signal(str)     # flash-probe summary line
    supportMsg = Signal(str)        # procedure instructions (visible on ROM tab)
    sessionLogged = Signal(str)      # session id / db info

    def __init__(
        self,
        transport,
        echo: bool = True,
        poll_interval: float = 0.15,
        record: bool = True,
        db_path: str | None = None,
        label: str = "",
        auto_scan: bool = True,
    ):
        super().__init__()
        self.transport = transport
        self.echo = echo
        self.poll_interval = poll_interval
        self.record = record
        self.db_path = db_path
        self.label = label
        self.auto_scan = auto_scan
        self.store = None
        self.session_id: int | None = None
        self.ecm_id_hex = ""
        self._running = False
        self._command: str | None = None
        self._rom_job: tuple[str, int] | None = None
        self._rom_cancel = False
        self._flash_job: str | None = None
        self._recover_job: str | None = None
        self._last_battery: float | None = None
        self._scan_job: str | None = None
        self._auto_scan_done = False
        self._frame_log = None
        self._frame_log_path = ""

    def _on_frame_pair(self, direction: str, frame: bytes) -> None:
        hexs = frame.hex(" ").upper()
        self.frameLogged.emit(direction, hexs)
        if self._frame_log is not None:
            try:
                self._frame_log.write(f"{direction}\t{hexs}\n")
                self._frame_log.flush()
            except Exception:
                pass

    # -- control (called from the GUI thread) ------------------------------
    def stop(self) -> None:
        self._running = False
        self._rom_cancel = True

    def request_dtc_read(self) -> None:
        self._command = "dtc_read"

    def request_dtc_clear(self) -> None:
        self._command = "dtc_clear"

    def request_rom_read(self, path: str, size_kb: int = 512,
                         auto_size: bool = False) -> None:
        self._rom_cancel = False
        self._rom_job = (path, size_kb, auto_size)

    def request_rom_cancel(self) -> None:
        self._rom_cancel = True

    def request_flash_write(self, path: str) -> None:
        self._flash_job = path

    def request_recover(self, bin_path: str) -> None:
        self._recover_job = bin_path

    def request_table_scan(self, out_base: str) -> None:
        self._scan_job = out_base

    def request_flash_probe(self) -> None:
        self._command = "flash_probe"

    # -- worker thread -----------------------------------------------------
    def run(self) -> None:
        import serial  # noqa: F401  (fail fast with a clear message)

        self._running = True
        link = KLineLink(self.transport, echo=self.echo)
        link.on_frame = self._on_frame_pair
        ecu = HondaECU(link)

        if self.record:
            try:
                from ..core.storage import SessionStore
                self.store = SessionStore(self.db_path)
            except Exception as exc:
                self.messageLogged.emit(tr("w.db_unavailable", err=exc))
                self.store = None

        try:
            from pathlib import Path
            log_path = Path(self.db_path).parent / (
                f"frames_{time.strftime('%Y%m%d_%H%M%S')}.log"
            )
            self._frame_log = open(log_path, "a", encoding="utf-8")
            self._frame_log_path = str(log_path)
        except Exception as exc:
            self.messageLogged.emit(tr("w.frame_log_unavailable", err=exc))
            self._frame_log = None

        try:
            self.transport.open()
        except Exception as exc:  # SerialException etc.
            self.stateChanged.emit(f"error: {exc}")
            return

        # RECOVERY: standalone flow (ECU stuck after a failed write)
        if self._recover_job:
            bin_path = self._recover_job
            self._recover_job = None
            self._run_recover_full(ecu, bin_path)

        try:
            failures = 0
            while self._running:
                if not self._establish_session(ecu):
                    failures += 1
                    if failures >= 12:
                        self.stateChanged.emit(tr("w.ecu_silent"))
                        self._running = False
                        break
                    if self._running:
                        time.sleep(1.0)
                    continue
                failures = 0
                self.stateChanged.emit("connected")
                self._start_recording(ecu)
                self._poll_loop(ecu)
        finally:
            self._stop_recording()
            if self._frame_log is not None:
                try:
                    self._frame_log.close()
                except Exception:
                    pass
                self._frame_log = None
            try:
                self.transport.close()
            except Exception:
                pass
            self.stateChanged.emit("disconnected")

    def _start_recording(self, ecu: HondaECU) -> None:
        if not self.store or self.session_id is not None:
            return
        try:
            from ..core.frames import parse_ecm_id
            ecm_raw = ecu.ecm_id()
            info = parse_ecm_id(ecm_raw)
            self.ecm_id_hex = ecm_raw.hex(" ").upper()
            self.session_id = self.store.start_session(label=self.label, ecm_id=self.ecm_id_hex)
            self.sessionLogged.emit(
                tr(
                    "w.session_line",
                    sid=self.session_id, ver=info['version'],
                    db=self.store.db_path, log=self._frame_log_path,
                )
            )
        except Exception as exc:
            self.messageLogged.emit(tr("w.session_start_failed", err=exc))

    def _stop_recording(self) -> None:
        if self.store and self.session_id is not None:
            try:
                self.store.end_session(self.session_id)
            except Exception:
                pass
        self.session_id = None

    def _establish_session(self, ecu: HondaECU) -> bool:
        try:
            if ecu.wake_and_init(attempts=2):
                self.messageLogged.emit(tr("w.ecu_awake"))
                return True
            self.stateChanged.emit(tr("w.ecu_no_response"))
        except Exception as exc:
            self.stateChanged.emit(f"error: {exc}")
        return False

    def _poll_loop(self, ecu: HondaECU) -> None:
        self._maybe_auto_scan(ecu)
        while self._running:
            if self._rom_job:
                job = self._rom_job
                self._rom_job = None
                self._run_rom_read(ecu, job)
                continue
            if self._flash_job:
                path = self._flash_job
                self._flash_job = None
                self._run_flash_write(ecu, path)
                continue
            if self._command:
                self._handle_command(ecu, self._command)
                self._command = None
                continue
            if self._scan_job:
                out_base = self._scan_job
                self._scan_job = None
                self.stateChanged.emit("scanning")
                try:
                    self._run_table_scan(ecu, out_base)
                except Exception as exc:
                    self.romFinished.emit(tr("w.scan_error", err=exc))
                self.stateChanged.emit("connected")
                continue
            try:
                ecu.ensure_awake()
                data = ecu.read_live()
                self.liveUpdated.emit(data)
                if self.store and self.session_id is not None:
                    self.store.add_sample(self.session_id, data)
                self._last_battery = data.get("battery_v")
            except MaxRetriesError as exc:
                self.messageLogged.emit(tr("w.session_broken", err=exc))
                self.stateChanged.emit("reconnecting")
                return
            except Exception as exc:
                self.messageLogged.emit(tr("w.error_generic", err=exc))
                self.stateChanged.emit(f"error: {exc}")
                return
            time.sleep(self.poll_interval)

    def _handle_command(self, ecu: HondaECU, command: str) -> None:
        try:
            if command == "dtc_read":
                codes = ecu.read_dtcs()
                self.dtcUpdated.emit(codes)
                if self.store and self.session_id is not None:
                    self.store.add_dtc_event(self.session_id, "read", codes)
            elif command == "flash_probe":
                try:
                    from ..core.flash import probe_flash_access
                    self.messageLogged.emit(tr("rom.probe_started"))
                    results = probe_flash_access(
                        ecu, lambda m: self.messageLogged.emit(m)
                    )
                    ok = sum(1 for _l, answered, _r in results if answered)
                except Exception as exc:
                    self.probeFinished.emit(tr("common.error", err=exc))
                else:
                    self.probeFinished.emit(tr("rom.probe_done", ok=ok, n=len(results)))
            elif command == "dtc_clear":
                ecu.clear_dtcs()
                self.dtcCleared.emit()
                codes = ecu.read_dtcs()
                self.dtcUpdated.emit(codes)
                if self.store and self.session_id is not None:
                    self.store.add_dtc_event(self.session_id, "clear", codes)
        except Exception as exc:
            self.messageLogged.emit(tr("w.dtc_error", err=exc))

    def _maybe_auto_scan(self, ecu: HondaECU) -> None:
        """Policy: auto-scan once per ECU software version, resume partial scans.

        Skipped when: recording disabled (no store), simulator, already done
        in this worker session, or a full scan for this ECM id is in the DB.
        """
        if (
            not self.auto_scan
            or self._auto_scan_done
            or self.store is None
            or self.session_id is None
            or not self.ecm_id_hex
        ):
            return
        self._auto_scan_done = True
        try:
            if self.store.scan_exists_for(self.ecm_id_hex):
                self.messageLogged.emit(tr("w.auto_scan_skip"))
                return
            done_tids = self.store.scanned_tids_for(self.ecm_id_hex)
            missing = [t for t in range(256) if t not in done_tids]
            if not missing:
                self.store.mark_scan_done(self.ecm_id_hex, 0)
                return
            self.stateChanged.emit("scanning")
            self.messageLogged.emit(tr("w.auto_scan_progress", n=len(missing)))
            stamp = time.strftime("%Y%m%d_%H%M%S")
            base = str(Path(self.db_path).parent / "scans" / f"scan_auto_{stamp}")
            results = self._run_table_scan(ecu, base, tids=missing)
            n_data = sum(1 for t in missing if results.get(t))
            self.store.mark_scan_done(self.ecm_id_hex, n_data)
            self.messageLogged.emit(tr("w.auto_scan_done", n=n_data, base=base))
        except Exception as exc:
            self.messageLogged.emit(tr("w.auto_scan_failed", err=exc))

    def _run_recover_full(self, ecu: HondaECU, bin_path: str) -> None:
        """Standalone recovery: 7B door + full erase/write of the given bin."""
        self.stateChanged.emit("flash-writing")
        try:
            from ..core.flash import HondaFlasher
            flasher = HondaFlasher(ecu)
            self.messageLogged.emit(tr("w.recover_start"))

            def progress(stage: str, done: int, total: int) -> bool:
                pct = int(done * 100 / max(total, 1)) if total > 0 else 0
                self.flashProgress.emit(stage, pct)
                return False

            report = flasher.write_flash(
                bin_path, progress_cb=progress, recover_init=True
            )
            verify = report.get("verify")
            self.flashFinished.emit(
                tr(
                    "w.flash_ok",
                    blocks=report["blocks"], sec=report["seconds"],
                    cs=tr("w.cs_fixed") if report["checksum_fixed"] else tr("w.cs_ok"),
                    verify=verify,
                )
            )
            self.stateChanged.emit("connected")
        except Exception as exc:
            self.flashFinished.emit(tr("w.recover_error", err=exc))
            self.stateChanged.emit(f"error: {str(exc)[:100]}")

    def _run_flash_write(self, ecu: HondaECU, path: str) -> None:
        from ..core.flash import MIN_FLASH_VOLTAGE, HondaFlasher

        if self._last_battery is not None and self._last_battery < MIN_FLASH_VOLTAGE:
            self.flashFinished.emit(
                tr("w.flash_rejected", v=f"{self._last_battery:.1f}", min_v=MIN_FLASH_VOLTAGE)
            )
            return
        self.stateChanged.emit("flash-writing")
        try:
            flasher = HondaFlasher(ecu)

            def progress(stage: str, done: int, total: int) -> bool:
                pct = int(done * 100 / max(total, 1)) if total > 0 else 0
                self.flashProgress.emit(stage, pct)
                return False  # abort niemożliwy po starcie erase (pół-wgrany ECU)

            report = flasher.write_flash(
                path, progress_cb=progress,
                rom_size_kb=max(256, os.path.getsize(path) // 1024),
            )
            verify = report.get("verify")
            self.flashFinished.emit(
                tr(
                    "w.flash_ok",
                    blocks=report['blocks'], sec=report['seconds'],
                    cs=tr('w.cs_fixed') if report['checksum_fixed'] else tr('w.cs_ok'),
                    verify=verify,
                )
            )
        except Exception as exc:
            self.flashFinished.emit(tr("w.flash_error", err=exc))
        finally:
            self.stateChanged.emit("connected")

    def _run_table_scan(self, ecu: HondaECU, out_base: str, tids: list[int] | None = None) -> dict[int, str]:
        import json as _json

        table_ids = tids if tids is not None else list(range(256))
        results: dict[int, str] = {}
        out_dir = os.path.dirname(out_base)
        if out_dir:
            os.makedirs(out_dir, exist_ok=True)
        for tid in table_ids:
            hex_payload = ""
            try:
                hex_payload = ecu.read_table(tid).hex(" ").upper()
            except Exception:
                # session dropped mid-scan -> re-initialise and retry once
                try:
                    ecu.wake_and_init()
                    hex_payload = ecu.read_table(tid).hex(" ").upper()
                except Exception:
                    hex_payload = ""
            results[tid] = hex_payload
            self.scanProgress.emit(
                int((table_ids.index(tid) + 1) * 100 / len(table_ids))
            )
        with open(out_base + ".json", "w", encoding="utf-8") as f:
            _json.dump({f"0x{t:02X}": h for t, h in results.items()}, f, indent=1)
        with open(out_base + ".txt", "w", encoding="utf-8") as f:
            for tid, hex_payload in results.items():
                mark = " <-- " if hex_payload else ""
                f.write(f"0x{tid:02X}{mark}: {hex_payload or '(empty)'}\n")
        if self.store and self.session_id is not None:
            # store EVERY scanned table (empty payload = "table does not exist")
            # so that resume logic never re-checks it
            for tid, hex_payload in results.items():
                self.store.add_raw_table(self.session_id, tid, hex_payload)
        n = sum(1 for h in results.values() if h)
        self.scanFinished.emit(
            tr("w.scan_done", n=n, total=len(table_ids), base=out_base)
        )
        return results

    def _security_power_cycle(self, ecu: HondaECU, flasher) -> bool:
        """Guided ignition cycle: the security password is accepted only
        during ECU power-on boot (TunerPro-HondaECU procedure). Returns
        True when the ECU answered the password."""
        self.supportMsg.emit(tr("rom.sec_off"))
        self.messageLogged.emit(tr("rom.sec_off"))
        silent = 0
        deadline = time.time() + 25
        while time.time() < deadline and self._running:
            if self._rom_cancel:
                return False
            if ecu.wake_and_init(attempts=1):
                silent = 0
            else:
                silent += 1
                if silent >= 3:
                    break  # ECU is powered off now
            time.sleep(0.4)
        if silent < 3:
            self.supportMsg.emit(tr("rom.sec_off_timeout"))
            self.messageLogged.emit(tr("rom.sec_off_timeout"))
            return False
        time.sleep(1.0)  # let it fully power down
        self.supportMsg.emit(tr("rom.sec_on"))
        self.messageLogged.emit(tr("rom.sec_on"))
        deadline = time.time() + 30
        while time.time() < deadline and self._running:
            if self._rom_cancel:
                return False
            if ecu.wake_and_init(attempts=1):
                ok = flasher.security_access()
                msg = tr("rom.sec_result", result=("OK" if ok else "brak odpowiedzi"))
                self.supportMsg.emit(msg)
                self.messageLogged.emit(msg)
                return ok
            time.sleep(0.3)
        self.supportMsg.emit(tr("rom.sec_timeout"))
        self.messageLogged.emit(tr("rom.sec_timeout"))
        return False

    def _run_rom_read(self, ecu: HondaECU, job: tuple[str, int]) -> None:
        from ..core.flash import HondaFlasher

        path, size_kb, auto_size = job
        self.stateChanged.emit("rom-reading")
        try:
            directory = os.path.dirname(path)
            if directory:
                os.makedirs(directory, exist_ok=True)
            flasher = HondaFlasher(ecu)

            read_t0 = time.time()

            def progress(done: int, total: int) -> bool:
                elapsed = max(time.time() - read_t0, 0.001)
                rate = (done - start_offset) / elapsed  # B/s (average)
                eta = int(max(total - done, 0) / rate) if rate > 0 else 0
                self.romProgress.emit(
                    int(done * 100 / max(total, 1)), done, total, eta
                )
                return self._rom_cancel

            # Security Access: najpierw w biezacej sesji; jesli nieme —
            # procedura z cyklem zasilania (haslo w oknie rozruchu ECU)
            ecu.ensure_awake()
            sec_ok = flasher.security_access()
            if not sec_ok:
                sec_ok = self._security_power_cycle(ecu, flasher)
            # resume: jesli wybrany plik to niedokonczony zrzut — dopisz od konca
            start_offset = 0
            try:
                existing = os.path.getsize(path)
            except OSError:
                existing = 0
            if 0 < existing < size_kb * 1024:
                start_offset = existing
                self.messageLogged.emit(tr("rom.resume", size=existing))
            report = flasher.read_flash(
                out_path=path, rom_size_kb=size_kb, progress_cb=progress, chunk=12,
                with_security=False, start_offset=start_offset,
                auto_size=auto_size,
            )
            if report["aborted"]:
                summary = tr(
                    "w.rom_aborted",
                    bytes=report['bytes'], sec=report['seconds'], path=path,
                )
            else:
                cs = report["checksum_ok"]
                summary = tr(
                    "w.rom_ok",
                    bytes=report['bytes'], sec=report['seconds'], path=path,
                    cs=tr('w.cs_ok') if cs else tr('w.cs_bad'),
                    stored=report['checksum_stored'], computed=report['checksum_computed'],
                )
                if report.get("detected_kb"):
                    summary += tr("w.rom_detected", kb=report["detected_kb"])
            self.romFinished.emit(summary)
            self.stateChanged.emit("connected")
        except Exception as exc:
            self.romFinished.emit(tr("w.rom_error", err=exc))
            # honest state: the session may be stale - let the poll loop reconnect
            self.stateChanged.emit(f"error: {str(exc)[:100]}")
        finally:
            self._rom_cancel = False
