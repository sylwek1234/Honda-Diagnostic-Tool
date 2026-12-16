"""Command line interface - M0/M1 tools (no GUI yet).

    hvfr scan              list serial ports
    hvfr sim               full demo against the virtual ECU (no hardware)
    hvfr test --port COM3  bench test against the real ECU

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import argparse
import sys
import time

from . import __app_name__, __version__
from .core.exceptions import KLineError, MaxRetriesError
from .core.frames import hexdump
from .core.link import KLineLink
from .core.protocol import HondaECU
from .core.transport import MockEcuTransport, SerialKLineTransport, list_ports
from .sim import VirtualECU


def _print_session_summary(ecu: HondaECU, samples: int = 1, delay: float = 0.0) -> None:
    print(f"  wake/init: OK")
    ecm = ecu.ecm_id()
    print(f"  ECM ID (0x00): {hexdump(ecm)}")
    table = ecu.detect_live_table()
    print(f"  live table: 0x{table:02X}")
    for i in range(samples):
        data = ecu.read_live()
        print(
            f"  live[{i}]: rpm={data['rpm']:<5} ect={data['ect_c']:>5}°C "
            f"tps={data['throttle_pct']:>5}% bat={data['battery_v']:>5}V "
            f"map={data['map_mbar']:>4}mbar iat={data['iat_c']:>4}°C"
        )
        if delay:
            time.sleep(delay)
    dtcs = ecu.read_dtcs()
    print(f"  DTC: {dtcs if dtcs else 'brak / none'}")


def cmd_scan(_args: argparse.Namespace) -> int:
    ports = list_ports()
    if not ports:
        print("No serial ports found.")
        return 1
    print("Serial ports:")
    for p in ports:
        print(f"  {p}")
    return 0


def cmd_sim(args: argparse.Namespace) -> int:
    ecu_sim = VirtualECU(idle_timeout=2.0)
    transport = MockEcuTransport(ecu_sim)
    link = KLineLink(transport, echo=True)
    ecu = HondaECU(link)
    with transport:
        print(f"{__app_name__} v{__version__} - simulator demo")
        if not ecu.wake_and_init():
            print("ERROR: virtual ECU did not wake up (bug!)")
            return 1
        _print_session_summary(ecu, samples=args.samples, delay=args.delay)
        print("  clear DTC...")
        ecu.clear_dtcs()
        print(f"  DTC after clear: {ecu.read_dtcs() or 'brak / none'}")
    print("Simulator demo finished.")
    return 0


def cmd_test(args: argparse.Namespace) -> int:
    transport = SerialKLineTransport(args.port, echo=not args.no_echo)
    link = KLineLink(transport, echo=not args.no_echo, response_timeout=args.timeout)
    ecu = HondaECU(link)
    try:
        with transport:
            print(f"{__app_name__} v{__version__} - bench test on {args.port}")
            print("  (laptop on battery! no charger connected - ground loop risk)")
            if not ecu.wake_and_init():
                print("ERROR: ECU did not wake up.")
                print("  - check ignition ON, engine OFF")
                print("  - check adapter wiring (K-line on OBD pin 7)")
                print("  - try --no-echo if the adapter does not echo TX")
                return 2
            _print_session_summary(ecu)
    except KLineError as exc:
        print(f"ERROR: {exc}")
        return 3
    except Exception as exc:  # pragma: no cover - hardware errors
        print(f"ERROR: {type(exc).__name__}: {exc}")
        return 4
    print("Bench test finished - K-Line communication works.")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="hvfr", description=f"{__app_name__} v{__version__}")
    sub = parser.add_subparsers(dest="command", required=True)

    p_scan = sub.add_parser("scan", help="list serial ports")
    p_scan.set_defaults(func=cmd_scan)

    p_sim = sub.add_parser("sim", help="run demo against the virtual ECU")
    p_sim.add_argument("--samples", type=int, default=5)
    p_sim.add_argument("--delay", type=float, default=0.2)
    p_sim.set_defaults(func=cmd_sim)

    p_test = sub.add_parser("test", help="bench test against the real ECU")
    p_test.add_argument("--port", required=True, help="COM port, e.g. COM3")
    p_test.add_argument("--no-echo", action="store_true", help="adapter does not echo TX")
    p_test.add_argument("--timeout", type=float, default=0.5, help="response timeout (s)")
    p_test.set_defaults(func=cmd_test)

    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except KeyboardInterrupt:  # pragma: no cover
        print("\nInterrupted.")
        return 130


if __name__ == "__main__":
    sys.exit(main())
