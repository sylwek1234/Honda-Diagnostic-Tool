# Honda Diagnostic Tool — Android (MVP)

Wersja mobilna diagnostyki Hondy K-Line na **kabel KKL (FTDI FT232RL) + adapter USB-OTG**.

## Stack
- Kotlin + Jetpack Compose (Material 3)
- `usb-serial-for-android` (FTDI driver, USB-OTG) — 10400 bps, break 70/130 ms (Honda wake)
- Protokół przeniesiony 1:1 z `../src/honda_vfr800f_diagnostic/core` (frames/link/decode/honda)

## Zakres MVP
- **Tryb poziomy:** wszystko na jednym ekranie — status połączenia i wybór drugiej wartości w górnym pasku tytułowym; parametry live w kolumnie po lewej rozłożone równomiernie na całą wysokość (większa czcionka 12/14 sp), wykres po prawej; kompaktowe paski (górny 42 dp, dolna listwa zakładek 30 dp)
- Połączenie (**menu ⋮** w górnym pasku): SYMULATOR / Rozłącz, Odśwież USB, Połącz USB: <urządzenie> (FTDI przez OTG lub wbudowany symulator — działa bez kabla i bez ECU)
- LIVE (zakładka): status w jednej linii, wartości w **dwóch kolumnach** w pionie (większa czcionka: nazwa 12 sp, wartość 14 sp; „Parametr wartość jednostka” w jednej linii: RPM, ECT, TPS, MAP, Akumulator, Prędkość, Wtrysk, Zapłon, Próbki) + **jeden wykres na czarnym tle** z dwiema seriami i osobnymi osiami: RPM — czerwony (lewa oś 0–12000 obr/min), druga wybrana wartość — niebieski (prawa oś: ECT / TPS / MAP / Akumulator / Prędkość / Wtrysk)
- Wykres: przycisk **⏸ Pauza / ▶ Wznów** + **poziomy suwak przewijania** przez całą historię (obszar dotyku 40 dp, uchwyt 26 dp; tap lub przeciągnięcie, ruch suwakiem sam włącza pauzę; próbki dalej się rejestrują, wykres i parametry stoją na oglądanym momencie); bufor 3600 próbek (~9 min), okno 150 próbek (~22 s)
- Przyciski z zaokrągleniem 8 dp (nie półokrągłe); dolna listwa zakładek LIVE / DTC: 38 dp (pion), 30 dp (poziom)
- DTC (zakładka): odczyt (z tabeli ECM ID, przez aktywną sesję), opisy kodów na liście oraz **Udostępnij DTC** (raport tekstowy z kodami, hex i opisami)
- **Sesje i historia** (od 0.9.43): każda sesja live jest automatycznie nagrywana (próbki, metadane, zdarzenia DTC) do pliku `.hvfr` w `filesDir/sessions/` (format zgodny z importem w wersji Windows); zapis przy rozłączeniu, cykliczny checkpoint i ręcznie **menu ⋮ → „Zapisz sesję”**
- **Historia sesji** (menu ⋮ → „Historia sesji…”): lista zapisanych sesji, przyciski **Odtwórz** (replay na wykresie i parametrach: Pauza/Wznów, Stop, suwak przez całą sesję), **Udostępnij** (plik `.hvfr` przez FileProvider) i **Pełny log** (tekst: metadane, DTC, wszystkie próbki – też z menu ⋮ → „Pełny log sesji (udostępnij)”)
- **Automatyczna aktualizacja** (od 0.9.36): sprawdzanie manifestu przy starcie + **menu ⋮ → „Aktualizacje…”** (okno z wersją, statusem, przyciskami Sprawdź/Pobierz/Zainstaluj) → APK z SHA-256 → systemowy instalator
- Testy JVM: 23/23 (7 `FramesTest` + 9 `UpdaterTest` + 7 `SessionTest`)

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
- [x] Replay sesji (zapis `.hvfr`, historia, odtwarzanie, udostępnianie; od 0.9.43)
- [ ] Flash write (świadomie, z ostrzeżeniami)

GPL-3.0-or-later.
