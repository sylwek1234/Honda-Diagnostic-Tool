# Honda Diagnostic Tool

Diagnostyka Honda VFR800F (RC79, 2014-2017) - ECU Keihin 38770-MJM (rodzina PEP/SPC, 512 kB)
przez protokol **Honda K-Line** (10400 bps, wlasnosciowy - NIE OBD2).

GPL-3.0-or-later. Czesciowa referencja protokolu: HondaECU (GPL-3.0).

## Dokumentacja protokołu K-Line

- **[Tabele diagnostyczne ECU (RC79)](docs/KLINE-TABLES.md)** — pełne mapowanie bajtów tabel
  0x00/0x10/0x20/0x60/0x70/0xD0/**0xD1 (bieg + sprzęgło — odkryte 2026-12-24)**, metodologia A/B
  skanerem, licencja GPL-3.0-or-later.

## Pobieranie / Releases

Projekt ma **dwie niezalezne linie wersji** (osobne numery, wspolne repo):

| Aplikacja | Biezaca wersja | Kanal aktualizacji | Google Dysk (zawsze najnowsza) | GitHub Releases (tag) |
|---|---|---|---|---|
| **Windows 10 (EXE)** | 0.9.37 | [http://88.156.223.110/](http://88.156.223.110/) (auto-update w aplikacji) | [HondaDiagnosticTool.exe](http://88.156.223.110/android/dl.php?f=exe) | `v0.9.37-windows`, `v0.9.36-windows` |
| **Android (APK)** | 0.9.87+ | [http://88.156.223.110/android/](http://88.156.223.110/android/) (auto-update w aplikacji) | [HondaDiagnosticTool.apk](http://88.156.223.110/android/dl.php?f=apk) | `v0.9.XX-android` (najnowsze = Latest) |

- Windows EXE do recznego pobrania: [Google Dysk przez licznik](http://88.156.223.110/android/dl.php?f=exe), [Google Dysk bezposrednio](https://drive.google.com/file/d/1N8YL4HwsWg-A4vDFKZGrT-QYMLsng3Di/view?usp=sharing) lub [Releases -> v0.9.37-windows](https://github.com/sylwek1234/Honda-Diagnostic-Tool/releases/tag/v0.9.37-windows)
- Android APK do pierwszej instalacji: [Google Dysk przez licznik](http://88.156.223.110/android/dl.php?f=apk), [Google Dysk bezposrednio](https://drive.google.com/file/d/1bg98vwPWJE5l4UyrAVcmStBeimIkqXXo/view?usp=sharing), [http://88.156.223.110/android/](http://88.156.223.110/android/) lub [Releases -> v0.9.87-android](https://github.com/sylwek1234/Honda-Diagnostic-Tool/releases/tag/v0.9.87-android)
- Pliki na Dysku sa nadpisywane przy kazdym wydaniu — link zawsze daje najnowsza wersje
- Uwaga: panel "Releases" po prawej stronie repo pokazuje tylko jedno najnowsze wydanie
  (obecnie Android). Wersje PC znajdziesz w pelnej liscie [Releases](https://github.com/sylwek1234/Honda-Diagnostic-Tool/releases)
  pod tagami z sufiksem `-windows`.

## Autor

**Sylwester Kajor**
- E-mail: sylwek.kajor@gmail.com
- Kraj: POLSKA
- *I love my Honda VFR 800F* 💙

## Licencja

Program udostepniany na licencji **GNU GPL v3 lub nowszej** (GPL-3.0-or-later).
Pelny tekst licencji znajdziesz w pliku [LICENSE](LICENSE).

- Mozesz swobodnie uzywac, kopiowac, modyfikowac i rozpowszechniac program.
- Rozpowszechniajac program (lub modyfikacje) musisz zachowac licencje GPL-3.0
  i udostepnic kod zrodlowy.
- Program dostarczany jest BEZ JAKIEJKOLWIEK GWARANCJI.

Copyright (C) 2026 Sylwester Kajor

## Status

- [x] Warstwa ramek K-Line (checksum, budowa/parsowanie, retry, echo)
- [x] Transport szeregowy (KKL FTDI / COM) + wybudzanie ECU (break 70 ms / 120 ms)
- [x] Symulator ECU (pelny stos dziala bez motocykla; wirtualny ROM z checksuma)
- [x] Protokol: wake, init, tryb diagnostyczny, ECM ID, tabele live (0x11 auto-detekcja), O2 (0x20/0x21), DTC read/clear (eksperymentalne)
- [x] CLI: `hvfr scan` / `hvfr sim` / `hvfr test --port COMx`
- [x] **GUI (PySide6 + pyqtgraph): dashboard live, wykres RPM/ECT, DTC, log ramek; `hvfr-gui [--sim]`**
- [x] **ROM read/backup: security access, odczyt 8B/chunk, walidacja checksumy, postep/anulowanie, zapis czesciowy**
- [x] 28 testow jednostkowych (pytest) - PASS
- [x] **Historia sesji (SQLite): telemetria, zdarzenia DTC, eksport CSV - zakladka "Historia"**
- [x] **Baza DTC (PL) z plikiem nadpisan uzytkownika (dtc_overrides.json) - wstepna, do potwierdzenia SM RC79**
- [x] **Skaner tabel 0x00-0xFF (zakladka "Skaner tabel") -> JSON+TXT, samosprawiany po zerwaniu sesji**
- [x] **Flash ECU write: init/erase/write 128B/post-write + recover, checksuma pliku (fix), bramka napiecia 12,5 V, przycisk aktywny po walidowanym backupie**
- [x] 48 testow jednostkowych (pytest) - PASS
- [ ] Pelna baza DTC z Service Manual RC79 - po sesji na motocyklu
- [ ] Weryfikacja write na prawdziwym ECU (pierwsze wgranie = re-flash wlasnego backupu)

## Przenoszenie na inny komputer / laptop offline

**Wariant A - samodzielny EXE (zalecany, np. laptop w garazu bez sieci):**
1. Na komputerze z internetem: `build-exe.bat` (dwuklik) -> `C:\HVFR\dist\HondaVFR800FDiagnostic.exe`
2. Skopiuj EXE na docelowy komputer (pendrive) - dziala bez Pythona i bez sieci
3. (opcjonalnie) plik `SIM.bat` obok EXE uruchamia tryb symulatora
4. Sterownik FTDI - Windows zwykle sam po wpieciu KKL

**Wariant B - instalacja z kodu:**
1. Skopiuj folder projektu (bez `.venv`) na lokalny dysk, np. `C:\HVFR`
2. Dwuklik `install.bat` (wymaga Pythona 3.9+ na docelowym komputerze)
3. Skopiuj tez `backups\*.bin` (backupy ROM)

## Automatyczna aktualizacja (EXE)

Wersja EXE sama sprawdza serwer aktualizacji: **http://88.156.223.110/** (manifest: `/manifest.json`).

- przy starcie (menu `Aktualizacje` -> `Sprawdzaj przy starcie` mozna wylaczyc)
- recznie: menu `Aktualizacje` -> `Sprawdz aktualizacje...`
- nowa wersja: pobranie z paskiem postepu, weryfikacja SHA-256, podmiana EXE i restart

Publikacja nowej wersji (po zmianach na W: i podniesieniu `__version__`):
`publish-update.bat` (build EXE -> upload na serwer -> manifest + strona pobierania).
Klucz SSH do serwera: `%USERPROFILE%\.ssh\hvfr_update_ed25519` (poza repo).
Zmienna `HVFR_UPDATE_URL` nadpisuje adres manifestu (np. do testow).

## Backup ROM (v0.2.0)

GUI: panel "ROM/mapa" -> rozmiar 512 kB (VFR800F MJM) -> "Zgraj ROM (backup)..."
- security access (klucz "HelloHowAreYou") + odczyt po 8 B (protokol z HondaECU, GPL)
- pasek postepu + anulowanie (plik czesciowy zostaje zapisany)
- po zakonczeniu: walidacja checksumy ROM (0x7FFF8 dla 512 kB)
- czas: ~10-40 min przy 10400 bps; zaplon ON, laptop na baterii

## Instalacja (Windows 10)

1. **Python 3.11/3.12** - https://www.python.org/downloads/ (zaznacz "Add Python to PATH")
2. **Sterownik FTDI VCP** - Windows 10 zwykle instaluje sam po wpieciu KKL;
   jak nie: https://ftdichip.com/drivers/ (Virtual COM Port)
3. Projekt (w katalogu projektu):

```
py -3 -m venv .venv
.venv\Scripts\pip install -e .[gui]
```

## GUI (M3)

```
hvfr-gui            # prawdziwy sprzet - wybierz port COM w oknie
hvfr-gui --sim      # wirtualne ECU - caly GUI bez motocykla
```

- pasek polaczenia (port, echo, status)
- **menu `Język / Language` -> Polski / English** (wybor zapamietuje sie w
  `%LOCALAPPDATA%\HVFR\config.json`, zmiana wymaga restartu aplikacji)
- dashboard live: RPM (duzy), ECT, TPS, napiecie, MAP, IAT, predkosc, wtrysk, zaplon
- wykres RPM/ECT (pyqtgraph)
- DTC: odczyt + kasowanie (z potwierdzeniem)
- log ramek TX/RX (hex) + przycisk "Zapisz log..." (TXT)

## Uzycie (CLI)

```
# lista portow COM
hvfr scan

# test polaczenia z ECU (wake + init + ECM ID + probka live + DTC)
hvfr test --port COM3

# demonstracja na symulatorze (bez sprzetu)
hvfr sim
```

## Sprzet

- Interfejs KKL/FTDI (przezroczysty K-line, np. kabel VAG-COM 409) + adapter Honda 4-pin -> OBD2
- UWAGA: laptop na baterii podczas polaczenia (petla masy przez ladowarki)

## Ostrzezenie

Uzytek na wlasna odpowiedzialnosc. Operacje zapisu ECU (faza 2) wymagaja backupu ROM.

## ROM images

Stock ECU ROM (512 kB, ECU Keihin 38770-MJM, soft MJMA307) - dump from a VFR800F RC79, checksum validated @ 0x7FFF8:


oms/honda_keihin_spc560_01017A0103_MJMA307_4839ee08.bin - SHA-256 539f3af6c7424c05284c93e3d25babca67f3697b5894164a8863fca41f09db6c`r



## Looking for an XDF (call for help / APEL)

**We are looking for an XDF (TunePro definition) for the Honda ECU 38770-MJM-D14 (soft MJMA307, 512 kB, checksum @ 0x7FFF8).**
Maybe you have one? Any lead helps - even a partial or D13 (MJMA305) definition would speed up reverse engineering
(the validated stock dump is in [roms/](roms/) for diffing).

Polish: Szukamy pliku XDF (definicje TunePro) do ECU 38770-MJM-D14 (soft MJMA307, 512 kB, checksuma @ 0x7FFF8).
Jesli ktos ma - daj znac! Przyda sie nawet czesciowa definicja albo XDF do D13 (MJMA305) - stockowy dump
jest w [roms/](roms/) do porownania (diff).

**Contact:** open a GitHub Issue or e-mail sylwek.kajor@gmail.com
