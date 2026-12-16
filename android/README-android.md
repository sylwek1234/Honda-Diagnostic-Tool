# Honda Diagnostic Tool — Android (MVP)

Wersja mobilna diagnostyki Hondy K-Line na **kabel KKL (FTDI FT232RL) + adapter USB-OTG**.

## Stack
- Kotlin + Jetpack Compose (Material 3)
- `usb-serial-for-android` (FTDI driver, USB-OTG) — 10400 bps, break 70/130 ms (Honda wake)
- Protokół przeniesiony 1:1 z `../src/honda_vfr800f_diagnostic/core` (frames/link/decode/honda)

## Zakres MVP
- Połączenie: FTDI przez OTG lub wbudowany **SYMULATOR** (fazy jazdy)
- LIVE: tabele 0x10/0x11 (RPM, ECT, TPS, MAP, akumulator, prędkość, wtrysk) + wykres RPM
- DTC: odczyt (z tabeli ECM ID)

## Build
```
gradle -p android assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```
Wymaga JDK 17 + Android SDK (platform 34, build-tools 34).
`local.properties` (sdk.dir) — lokalny, nie w repo.

## Roadmapa
- [ ] Odczyt ROM (backup) — security z cyklem zapłonu, AUTO rozmiar
- [ ] Replay sesji
- [ ] Flash write (świadomie, z ostrzeżeniami)

GPL-3.0-or-later.
