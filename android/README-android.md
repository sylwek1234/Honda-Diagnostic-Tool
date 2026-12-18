# Honda Diagnostic Tool — Android (MVP)

Wersja mobilna diagnostyki Hondy K-Line na **kabel KKL (FTDI FT232RL) + adapter USB-OTG**.

## Stack
- Kotlin + Jetpack Compose (Material 3)
- `usb-serial-for-android` (FTDI driver, USB-OTG) — 10400 bps, break 70/130 ms (Honda wake)
- Protokół przeniesiony 1:1 z `../src/honda_vfr800f_diagnostic/core` (frames/link/decode/honda)

## Zakres MVP
- Połączenie (**menu ⋮** w górnym pasku): SYMULATOR / Rozłącz, Odśwież USB, Połącz USB: <urządzenie> (FTDI przez OTG lub wbudowany symulator — działa bez kabla i bez ECU)
- LIVE (zakładka): status w jednej linii, wartości w siatce **3 kolumny × 3 rzędy** („Parametr wartość jednostka” w jednej linii: RPM, ECT, TPS, MAP, Akumulator, Prędkość, Wtrysk, Zapłon, Próbki) + **jeden wykres na czarnym tle** z dwiema seriami i osobnymi osiami: RPM — czerwony (lewa oś 0–12000 obr/min), druga wybrana wartość — niebieski (prawa oś: ECT / TPS / MAP / Akumulator / Prędkość / Wtrysk)
- Wykres: przycisk **⏸ Pauza / ▶ Wznów** + **poziomy suwak przewijania** (ruch suwakiem sam włącza pauzę; próbki dalej się rejestrują, wykres stoi); bufor 3600 próbek (~9 min), okno 150 próbek (~22 s)
- Dolny pasek zakładek LIVE / DTC: kompaktowy (44 dp)
- DTC (zakładka): odczyt (z tabeli ECM ID, przez aktywną sesję)
- **Automatyczna aktualizacja** (od 0.9.36): sprawdzanie manifestu przy starcie + **menu ⋮ → „Aktualizacje…”** (okno z wersją, statusem, przyciskami Sprawdź/Pobierz/Zainstaluj) → APK z SHA-256 → systemowy instalator

## Aktualizacje
- Manifest: `http://88.156.223.110/android/manifest.json`
  (katalog na serwerze: `/var/www/BACKUP/HondaDiagnosticTool`, nginx `location /android/`)
- Publikacja po zbudowaniu APK (z `C:\HVFR`):
  `.venv\Scripts\python.exe tools\publish_android.py`
  (upload po kluczu `~/.ssh/hvfr_update_ed25519`, archiwum poprzedniej wersji w `versions/`)
- Pierwsza instalacja po zmianie: pobierz APK ze strony `http://88.156.223.110/android/`;
  kolejne wersje aplikacja zaproponuje sama. Android wymaga zgody „Instaluj nieznane aplikacje”.

## Build
```
gradle -p android test assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
```
Wymaga JDK 17 + Android SDK (platform 34, build-tools 34).
`local.properties` (sdk.dir) — lokalny, nie w repo.
Uwaga: Gradle nie lubi build-outputów na udziale sieciowym (W:) — buduj z kopii na C:
(np. `C:\HVFR-android`).

## Roadmapa
- [ ] Odczyt ROM (backup) — security z cyklem zapłonu, AUTO rozmiar
- [ ] Replay sesji
- [ ] Flash write (świadomie, z ostrzeżeniami)

GPL-3.0-or-later.
