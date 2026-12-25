"""Lightweight i18n for the GUI (Polish / English).

Design goals:
- zero dependencies, no Qt coupling (usable from core and worker threads)
- `tr("key", **kwargs)` returns the string for the current language
- the choice is persisted in a tiny config.json next to the sessions DB
- unknown keys return the key itself, so a missing entry never crashes the UI

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import json
import locale
import os
from pathlib import Path

SUPPORTED = ("pl", "en")
DEFAULT_LANGUAGE = "pl"

_current = DEFAULT_LANGUAGE

# {key: {lang: text}} - texts with {placeholders} are .format()-ed by tr().
STRINGS: dict[str, dict[str, str]] = {
    # -- tabs ---------------------------------------------------------------
    "tabs.dashboard": {"pl": "Dashboard", "en": "Dashboard"},
    "tabs.dtc": {"pl": "Błędy (DTC)", "en": "Faults (DTC)"},
    "tabs.rom": {"pl": "ROM / Flash", "en": "ROM / Flash"},
    "tabs.scanner": {"pl": "Skaner tabel", "en": "Table scanner"},
    "tabs.history": {"pl": "Historia sesji", "en": "Session history"},
    "tabs.log": {"pl": "Log ramek", "en": "Frame log"},
    # -- menus / about ------------------------------------------------------
    "menu.help": {"pl": "&Pomoc", "en": "&Help"},
    "menu.about": {"pl": "&O programie...", "en": "&About..."},
    "menu.language": {"pl": "&Język / Language", "en": "&Language / Język"},
    "menu.lang_pl": {"pl": "&Polski", "en": "&Polski (Polish)"},
    "menu.lang_en": {"pl": "&Angielski (English)", "en": "&English"},
    # -- self-update --------------------------------------------------------
    "menu.updates": {"pl": "&Aktualizacje", "en": "&Updates"},
    "menu.check_updates": {"pl": "&Sprawdź aktualizacje...", "en": "&Check for updates..."},
    "menu.auto_updates": {"pl": "Sprawdzaj przy starcie", "en": "Check at startup"},
    "upd.title": {"pl": "Aktualizacja", "en": "Update"},
    "upd.checking": {"pl": "Sprawdzam aktualizacje...", "en": "Checking for updates..."},
    "upd.latest": {
        "pl": "Masz najnowszą wersję ({version}).",
        "en": "You have the latest version ({version}).",
    },
    "upd.available": {
        "pl": "Dostępna jest nowa wersja {new} (masz {current}).",
        "en": "A new version {new} is available (you have {current}).",
    },
    "upd.notes": {"pl": "Co nowego:\n{notes}", "en": "What's new:\n{notes}"},
    "upd.no_notes": {"pl": "Brak opisu zmian.", "en": "No release notes."},
    "upd.now": {"pl": "Aktualizuj teraz", "en": "Update now"},
    "upd.later": {"pl": "Później", "en": "Later"},
    "upd.skip": {"pl": "Pomiń tę wersję", "en": "Skip this version"},
    "upd.downloading": {"pl": "Pobieram aktualizację...", "en": "Downloading update..."},
    "upd.cancel": {"pl": "Anuluj", "en": "Cancel"},
    "upd.check_failed": {
        "pl": "Nie udało się sprawdzić aktualizacji:\n{err}",
        "en": "Could not check for updates:\n{err}",
    },
    "upd.download_failed": {
        "pl": "Nie udało się pobrać aktualizacji:\n{err}",
        "en": "Could not download the update:\n{err}",
    },
    "upd.cancelled": {"pl": "Pobieranie anulowane.", "en": "Download cancelled."},
    "upd.ready": {
        "pl": "Pobrano wersję {version}.\nZamknąć aplikację, podmienić plik i uruchomić ponownie?",
        "en": "Version {version} downloaded.\nClose the app, replace the file and restart?",
    },
    "upd.installing": {
        "pl": "Instaluję aktualizację i uruchamiam ponownie...",
        "en": "Installing the update and restarting...",
    },
    "upd.install_failed": {
        "pl": "Nie udało się zainstalować aktualizacji:\n{err}",
        "en": "Could not install the update:\n{err}",
    },
    "upd.dev_mode": {
        "pl": "Pobrano nową wersję do:\n{path}\n\nTa kopia działa ze źródeł (nie EXE) — automatyczna podmiana jest dostępna tylko w wersji EXE.",
        "en": "New version downloaded to:\n{path}\n\nThis copy runs from source (not the EXE) — automatic replacement works only in the EXE build.",
    },
    "restart.question": {
        "pl": "Zmiana języka wymaga ponownego uruchomienia aplikacji.\nZrestartować teraz?",
        "en": "Changing the language requires an application restart.\nRestart now?",
    },
    "about.title": {"pl": "O programie - {name}", "en": "About - {name}"},
    "about.text": {
        "pl": (
            "<b>{name}</b> v{version}<br><br>"
            "Diagnostyka Honda VFR800F (RC79) przez protokół Honda K-Line.<br><br>"
            "<b>Autor:</b> {author}<br>"
            "<b>E-mail:</b> {email}<br>"
            "<b>Kraj:</b> POLSKA<br>"
            "<i>I love my Honda VFR 800F</i><br><br>"
            "Licencja: <b>GNU GPL v3 lub nowsza</b> (GPL-3.0-or-later).<br>"
            "Program dostarczany jest BEZ JAKIEJKOLWIEK GWARANCJI.<br>"
            "Pełny tekst licencji: plik LICENSE."
        ),
        "en": (
            "<b>{name}</b> v{version}<br><br>"
            "Diagnostics for the Honda VFR800F (RC79) over the Honda K-Line protocol.<br><br>"
            "<b>Author:</b> {author}<br>"
            "<b>E-mail:</b> {email}<br>"
            "<b>Country:</b> POLAND<br>"
            "<i>I love my Honda VFR 800F</i><br><br>"
            "License: <b>GNU GPL v3 or later</b> (GPL-3.0-or-later).<br>"
            "This program comes with ABSOLUTELY NO WARRANTY.<br>"
            "Full license text: the LICENSE file."
        ),
    },
    # -- settings / about dialog (Windows) ----------------------------------
    "menu.program": {"pl": "&Program", "en": "&Program"},
    "menu.settings": {"pl": "&Ustawienia...", "en": "&Settings..."},
    "settings.title": {"pl": "Ustawienia", "en": "Settings"},
    "settings.close": {"pl": "Zamknij", "en": "Close"},
    "settings.dark": {"pl": "Tryb ciemny", "en": "Dark mode"},
    "settings.dark_desc": {
        "pl": "Ciemny motyw całej aplikacji (okna, przyciski, tła). Działa od razu i jest zapamiętywany.",
        "en": "Dark theme for the whole app (dialogs, buttons, backgrounds). Applies instantly and is remembered.",
    },
    "settings.live_title": {
        "pl": "Wartości na żywo  ({n}/{max})",
        "en": "Live values  ({n}/{max})",
    },
    "settings.live_desc": {
        "pl": "Wybierz, które wartości pokazywać w trybie live (maksymalnie 8). Licznik Próbki jest zawsze widoczny.",
        "en": "Choose which values to show in live mode (up to 8). The Samples counter is always visible.",
    },
    "settings.autoconnect": {
        "pl": "Autoconnect (połączenie po podłączeniu kabla)",
        "en": "Autoconnect (connect when the cable is plugged)",
    },
    "settings.autoconnect_desc": {
        "pl": "Aplikacja sama łączy się z ECU po podłączeniu kabla i ponawia próbę, aż zapłon będzie włączony. Przerwa w zapłonie do 3 min nie kończy sesji; dłuższa zapisuje sesję i wznawia połączenie automatycznie.",
        "en": "The app connects to the ECU on its own once the cable is plugged and retries until the ignition is on. An ignition-off stop of up to 3 min keeps the session; a longer one saves it and reconnects automatically.",
    },
    "settings.save_sessions": {"pl": "Zapisuj sesje (.hvfr)", "en": "Save sessions (.hvfr)"},
    "settings.save_sessions_desc": {
        "pl": "Automatycznie zapisuje próbki i DTC do historii z możliwością odtworzenia i udostępnienia.",
        "en": "Automatically saves samples and DTC events to the history, with replay and sharing.",
    },
    "settings.save_logs": {"pl": "Zapisuj pełny log tekstowy", "en": "Save full text log"},
    "settings.save_logs_desc": {
        "pl": "Tworzy czytelny plik .txt z każdą próbką i zdarzeniem DTC gotowy do wysłania.",
        "en": "Creates a readable .txt file with every sample and DTC event, ready to send.",
    },
    "settings.echo": {"pl": "Echo adaptera KKL (odbicie TX)", "en": "KKL adapter echo (TX echo)"},
    "settings.echo_desc": {
        "pl": "Domyślnie włączone (aplikacja najpierw odrzuca echo nadanej ramki, jak w kablach VAG KKL). Wyłącz, jeśli używasz adaptera z separacją linii.",
        "en": "Enabled by default (the app discards the echo of sent frames first, like VAG KKL cables). Turn it off if you use an adapter with line isolation.",
    },
    # -- live values (selection labels, dashboard cells) --------------------
    "live.rpm": {"pl": "RPM", "en": "RPM"},
    "live.speed": {"pl": "Prędkość", "en": "Speed"},
    "live.tps": {"pl": "TPS", "en": "TPS"},
    "live.map": {"pl": "MAP", "en": "MAP"},
    "live.inj": {"pl": "Wtrysk", "en": "Injector"},
    "live.ign": {"pl": "Zapłon", "en": "Ignition"},
    "live.ect": {"pl": "ECT", "en": "ECT"},
    "live.iat": {"pl": "IAT", "en": "IAT"},
    "live.bat": {"pl": "Akumulator", "en": "Battery"},
    "live.fuel": {"pl": "Spalanie", "en": "Fuel"},
    "live.samples": {"pl": "Próbki", "en": "Samples"},
    # -- about dialog (Windows) ---------------------------------------------
    "about.version": {"pl": "Wersja: {version}", "en": "Version: {version}"},
    "about.install_id": {"pl": "ID instalacji: {id}", "en": "Installation ID: {id}"},
    "about.copied": {"pl": "(skopiowano ✓)", "en": "(copied ✓)"},
    "about.copy_tip": {
        "pl": "Kliknij, aby skopiować ID instalacji",
        "en": "Click to copy the installation ID",
    },
    "about.install_id_hint": {
        "pl": "Podaj ten identyfikator przy wysyłce logu — dzięki niemu dane na serwerze można dopasować do Twojej aplikacji.",
        "en": "Give this identifier when sending a log - it lets the server data be matched to your app installation.",
    },
    "about.desc": {
        "pl": "Diagnostyka Honda VFR800F (RC79) przez Honda K-Line (kabel KKL).",
        "en": "Diagnostics for the Honda VFR800F (RC79) over Honda K-Line (KKL cable).",
    },
    "about.author": {"pl": "Autor: {author} (Polska)", "en": "Author: {author} (Poland)"},
    "about.download_page": {"pl": "🌐 Strona pobierania (Windows)", "en": "🌐 Download page (Windows)"},
    "about.github": {"pl": "GitHub: sylwek1234/Honda-Diagnostic-Tool", "en": "GitHub: sylwek1234/Honda-Diagnostic-Tool"},
    "about.license": {
        "pl": "Licencja: GNU GPL v3 lub nowsza (GPL-3.0-or-later).",
        "en": "License: GNU GPL v3 or later (GPL-3.0-or-later).",
    },
    "about.love": {"pl": "I love my Honda VFR 800F 💙", "en": "I love my Honda VFR 800F 💙"},
    "about.close": {"pl": "Zamknij", "en": "Close"},
    # -- connection bar -----------------------------------------------------
    "conn.port": {"pl": "Port:", "en": "Port:"},
    "conn.refresh": {"pl": "Odśwież", "en": "Refresh"},
    "conn.echo": {"pl": "Echo (KKL)", "en": "Echo (KKL)"},
    "conn.echo_tip": {
        "pl": (
            "K-Line to jedno-przewodowa magistrala: adapter słyszy własne transmisje.\n"
            "Zaznaczone = aplikacja najpierw odrzuca własny echo, potem czyta odpowiedź ECU\n"
            "(typowe dla kabli KKL/VAG). Odznacz, jeśli dostajesz 'no response'\n"
            "a ramki w logu wyglądają na poprawne - oznacza to adapter bez echo."
        ),
        "en": (
            "K-Line is a single-wire bus: the adapter hears its own transmissions.\n"
            "Checked = the app discards its own echo first, then reads the ECU reply\n"
            "(typical for KKL/VAG cables). Uncheck it if you get 'no response'\n"
            "while frames in the log look valid - that means an adapter without echo."
        ),
    },
    "conn.connect": {"pl": "Połącz", "en": "Connect"},
    "conn.disconnect": {"pl": "Rozłącz", "en": "Disconnect"},
    "conn.state_tip": {
        "pl": "Stan połączenia z ECU (2 × 0,5 cm)",
        "en": "ECU connection status (2 × 0.5 cm)",
    },
    "conn.port_sim": {"pl": "SYMULATOR", "en": "SIMULATOR"},
    "conn.no_ports": {"pl": "(brak portów)", "en": "(no ports)"},
    "conn.choose_port": {"pl": "Wybierz port COM.", "en": "Select a COM port."},
    "conn.connect_first": {"pl": "Najpierw połącz się z ECU.", "en": "Connect to the ECU first."},
    "conn.connecting_btn": {"pl": "Łączenie...", "en": "Connecting..."},
    "conn.ports_error": {"pl": "błąd listowania portów: {err}", "en": "port listing error: {err}"},
    # -- status bar / states ------------------------------------------------
    "status.ready": {"pl": "Gotowy - rozłączono", "en": "Ready - disconnected"},
    "status.sim_mode": {"pl": "Tryb symulatora", "en": "Simulator mode"},
    "st.connected": {"pl": "połączono z ECU", "en": "connected to ECU"},
    "st.connecting": {"pl": "łączenie...", "en": "connecting..."},
    "st.reconnecting": {"pl": "ponawianie...", "en": "retrying..."},
    "st.rom_reading": {"pl": "zgranie ROM w toku...", "en": "ROM read in progress..."},
    "st.flash_writing": {
        "pl": "zapis FLASH w toku — nie przerywaj!",
        "en": "FLASH write in progress — do not interrupt!",
    },
    "st.scanning": {"pl": "skanowanie tabel...", "en": "scanning tables..."},
    "st.disconnected": {"pl": "rozłączono", "en": "disconnected"},
    # -- dashboard ----------------------------------------------------------
    "dash.box": {"pl": "Parametry silnika (live)", "en": "Engine parameters (live)"},
    "dash.no_pyqtgraph": {
        "pl": "(pyqtgraph nie zainstalowany - brak wykresu)",
        "en": "(pyqtgraph not installed - no chart)",
    },
    "dash.rpm": {"pl": "Obroty (RPM)", "en": "Engine speed (RPM)"},
    "dash.ect": {"pl": "Temperatura płynu", "en": "Coolant temp"},
    "dash.tps": {"pl": "Przepustnica (TPS)", "en": "Throttle (TPS)"},
    "dash.iat": {"pl": "Temp. dolotu (IAT)", "en": "Intake temp (IAT)"},
    "dash.injector": {"pl": "Wtrysk", "en": "Injector"},
    "dash.battery": {"pl": "Napięcie instalacji", "en": "System voltage"},
    "dash.speed": {"pl": "Prędkość", "en": "Speed"},
    "dash.ignition": {"pl": "Kąt wyprzedzenia", "en": "Ignition advance"},
    "dash.fuel_lh": {"pl": "Spalanie chwilowe (szac.)", "en": "Instant fuel (est.)"},
    "dash.fuel_l100": {"pl": "Spalanie szacunkowe", "en": "Fuel (est.)"},
    "unit.rpm": {"pl": "obr/min", "en": "rpm"},
    "plot.title_dyn": {
        "pl": "RPM (lewa oś) / prawa oś — ostatnie {w} próbek (przewijaj paskiem)",
        "en": "RPM (left) / right axis — last {w} samples (scroll with the bar)",
    },
    "plot.sample": {"pl": "próbka", "en": "sample"},
    "chart.ch2_label": {"pl": "Prawa oś:", "en": "Right axis:"},
    "chart.window_label": {"pl": "Okno:", "en": "Window:"},
    "chart.live_btn": {"pl": "▶ LIVE", "en": "▶ LIVE"},
    "chart.pause_btn": {"pl": "⏸ PAUZA", "en": "⏸ PAUSE"},
    "chart.resume_btn": {"pl": "▶ WZNÓW", "en": "▶ RESUME"},
    "chart.pause_tip": {
        "pl": "Zamraża wykres i wskazania; zapis ramek i sesji działa dalej.",
        "en": "Freezes the chart and readings; frame/session recording keeps running.",
    },
    "chart.time_axis": {"pl": "czas wstecz [s]", "en": "time back [s]"},
    "chart.samples_axis": {"pl": "próbki wstecz", "en": "samples back"},
    "chart.rpm_axis": {"pl": "obr/min ×1000", "en": "RPM ×1000"},
    # -- DTC tab ------------------------------------------------------------
    "dtc.box": {"pl": "Diagnostyka błędów FI (DTC)", "en": "FI fault diagnostics (DTC)"},
    "dtc.current_read": {"pl": "Aktualny odczyt:", "en": "Current read:"},
    "dtc.read_btn": {"pl": "Odczytaj DTC", "en": "Read DTC"},
    "dtc.clear_btn": {"pl": "Kasuj DTC...", "en": "Clear DTC..."},
    "dtc.save_btn": {"pl": "Zapisz do pliku...", "en": "Save to file..."},
    "dtc.clear_journal_btn": {"pl": "Wyczyść dziennik", "en": "Clear journal"},
    "dtc.journal_caption": {
        "pl": "Dziennik zdarzeń DTC (odczyty, kasowania — z bazy sesji):",
        "en": "DTC event log (reads, clears — from the session DB):",
    },
    "dtc.hint": {
        "pl": (
            "Opisy kodów są wstępne (potwierdzenie: Service Manual RC79).\n"
            "Własne opisy można dodać plikiem dtc_overrides.json obok bazy sesji."
        ),
        "en": (
            "Code descriptions are preliminary (confirmation: RC79 Service Manual).\n"
            "Custom descriptions can be added via a dtc_overrides.json file next to the session DB."
        ),
    },
    "dtc.read_none": {"pl": "ODCZYT: brak zapisanych błędów ✓", "en": "READ: no stored faults ✓"},
    "dtc.read_codes": {"pl": "ODCZYT — kody błędów ({n}):", "en": "READ — fault codes ({n}):"},
    "dtc.cleared": {
        "pl": "KASOWANIE: pamięć błędów wykasowana (po kasowaniu: {codes})",
        "en": "CLEAR: fault memory erased (after clearing: {codes})",
    },
    "dtc.none_word": {"pl": "brak", "en": "none"},
    "dtc.save_dialog": {"pl": "Zapisz dziennik DTC", "en": "Save DTC log"},
    "dtc.log_header": {"pl": "{name} v{version} — dziennik DTC", "en": "{name} v{version} — DTC log"},
    "dtc.label_none": {
        "pl": "Ostatni odczyt: brak zapisanych błędów ✓",
        "en": "Last read: no stored faults ✓",
    },
    "dtc.label_codes": {
        "pl": "Ostatni odczyt: {n} kod(y) — szczegóły w dzienniku poniżej",
        "en": "Last read: {n} code(s) — see the log below",
    },
    "dtc.read_log": {"pl": "Odczytane DTC: {codes}", "en": "DTC read: {codes}"},
    "dtc.saved_log": {"pl": "Dziennik DTC zapisany: {path}", "en": "DTC log saved: {path}"},
    "dtc.cleared_log": {"pl": "DTC skasowane.", "en": "DTC cleared."},
    "dtc.clear_confirm_title": {"pl": "Kasowanie DTC", "en": "DTC clear"},
    "dtc.clear_confirm_text": {
        "pl": "Czy na pewno skasować wszystkie zapisane błędy z pamięci ECU?\n\n"
              "Tej operacji NIE można cofnąć. Kody znikną z pamięci sterownika "
              "(warto wcześniej zapisać raport przyciskiem „Udostępnij DTC”).",
        "en": "Really clear all stored fault codes from the ECU memory?\n\n"
              "This operation CANNOT be undone. The codes will disappear from the "
              "controller memory (save the report with 'Share DTC' first).",
    },
    "dtc.share_btn": {"pl": "Udostępnij DTC...", "en": "Share DTC..."},
    "dtc.report_title": {"pl": "Raport DTC", "en": "DTC report"},
    "dtc.report_header": {"pl": "{name} v{version} — raport DTC", "en": "{name} v{version} — DTC report"},
    "dtc.report_last_read": {"pl": "Ostatni odczyt DTC: {ts}", "en": "Last DTC read: {ts}"},
    "dtc.report_never": {"pl": "DTC nie było jeszcze odczytywane.", "en": "DTC have not been read yet."},
    "dtc.report_codes": {"pl": "Kody błędów ({n}):", "en": "Fault codes ({n}):"},
    "dtc.report_none": {"pl": "Brak kodów błędów — ECU nie zgłasza usterek.", "en": "No fault codes - the ECU reports no issues."},
    "dtc.report_dialog": {"pl": "Zapisz raport DTC", "en": "Save DTC report"},
    "dtc.report_saved": {
        "pl": "Raport DTC zapisany: {path}\nSkopiowano również do schowka.",
        "en": "DTC report saved: {path}\nAlso copied to the clipboard.",
    },
    "dtc.report_copied": {"pl": "Raport DTC skopiowany do schowka.", "en": "DTC report copied to the clipboard."},
    # -- common -------------------------------------------------------------
    "common.save_error": {"pl": "błąd zapisu: {err}", "en": "save error: {err}"},
    "common.saved": {"pl": "Zapisano: {path}", "en": "Saved: {path}"},
    "common.generated": {"pl": "wygenerowano: {ts}", "en": "generated: {ts}"},
    "common.error": {"pl": "błąd: {err}", "en": "error: {err}"},
    "common.cancel": {"pl": "Anuluj", "en": "Cancel"},
    # -- ROM / flash tab ----------------------------------------------------
    "rom.box": {
        "pl": "Backup ROM (odczyt mapy) — 512 kB (38770-MJM)",
        "en": "ROM backup (map read) — 512 kB (38770-MJM)",
    },
    "rom.read_btn": {"pl": "Pobierz ROM (backup)...", "en": "Download ROM (backup)..."},
    "rom.size_label": {"pl": "Rozmiar:", "en": "Size:"},
    "rom.size_auto": {"pl": "AUTO (wykryj)", "en": "AUTO (detect)"},
    "rom.start_log_auto": {
        "pl": "Pobieranie ROM (AUTO — rozmiar wykryty z odpowiedzi ECU): {path}",
        "en": "ROM read (AUTO — size detected from ECU responses): {path}",
    },
    "rom.probe_btn": {
        "pl": "Diagnostyka flash (test dostępu)",
        "en": "Flash diagnostics (access test)",
    },
    "rom.info": {
        "pl": "Backup zapisze caly ROM (soft + mapy) do pliku .bin z walidacja checksumy.",
        "en": "The backup writes the whole ROM (soft + maps) to a .bin file with checksum validation.",
    },
    "rom.save_dialog": {"pl": "Zapisz zrzut ROM", "en": "Save ROM dump"},
    "rom.rom_files": {"pl": "Pliki ROM (*.bin);;Wszystkie pliki (*)", "en": "ROM files (*.bin);;All files (*)"},
    "rom.backup_ready": {"pl": "Backup gotowy: {name}", "en": "Backup ready: {name}"},
    "rom.backup_needed": {
        "pl": "Wymagany zwalidowany backup ROM (512 kB) w C:\\HVFR\\backups",
        "en": "A checksum-validated ROM backup (512 kB) in C:\\HVFR\\backups is required",
    },
    "rom.done": {"pl": "Backup zakończony.\n\n", "en": "Backup finished.\n\n"},
    "rom.box_title": {"pl": "ROM", "en": "ROM"},
    "rom.probe_started": {
        "pl": "Diagnostyka flash: wyniki w logu ramek poniżej",
        "en": "Flash diagnostics: results in the frame log below",
    },
    "rom.probe_running": {"pl": "Diagnostyka... (~40 s)", "en": "Probing... (~40 s)"},
    "rom.reading_progress": {
        "pl": "Zgrano: {done} / {total} B  ({pct} %)  ·  zostało ~{eta}  ·  koniec szac. {end}",
        "en": "Read: {done} / {total} B  ({pct} %)  ·  ~{eta} left  ·  est. done {end}",
    },
    "rom.resume": {
        "pl": "Wykryto częściowy plik ({size} B) — wznawiam zgranie od tej pozycji...",
        "en": "Partial file detected ({size} B) — resuming the read from that offset...",
    },
    "rom.recover_btn": {"pl": "TRYB RECOVERY (7B)...", "en": "RECOVERY mode (7B)..."},
    "rom.recover_title": {"pl": "Recovery ECU", "en": "ECU recovery"},
    "rom.recover_confirm": {
        "pl": "TRYB RECOVERY — procedura awaryjna.\n\n"
              "Plik: {file}\n\n"
              "Program wejdzie w sesję recovery (7B), a następnie KASUJE i wgrywa "
              "pełny firmware z pliku.\n\n"
              "Użyj TYLKO gdy ECU nie odpowiada po nieudanym zapisie.\n"
              "Akumulator motocykla musi być naładowany.\n\nKontynuować?",
        "en": "RECOVERY mode - emergency procedure.\n\n"
              "File: {file}\n\n"
              "The app enters the recovery session (7B), then ERASES and writes "
              "the full firmware from the file.\n\n"
              "Use ONLY when the ECU does not respond after a failed write.\n"
              "The bike battery must be charged.\n\nContinue?",
    },
    "w.recover_start": {
        "pl": "RECOVERY: handshake 7B + security, potem erase/write...",
        "en": "RECOVERY: 7B handshake + security, then erase/write...",
    },
    "w.recover_error": {"pl": "BŁĄD RECOVERY: {err}", "en": "RECOVERY ERROR: {err}"},
    "rom.sec_info": {
        "pl": "Procedura odczytu wymaga cyklu zasilania ECU. Jeśli hasło nie zostanie "
              "przyjęte, program poprosi: WYŁĄCZ zapłon, a potem WŁĄCZ — hasło idzie "
              "w oknie rozruchu. Obserwuj komunikaty.",
        "en": "ROM read needs an ECU power cycle. If the password is rejected, the app "
              "will ask you to turn the ignition OFF, then ON — the password is sent "
              "during ECU boot. Watch the messages.",
    },
    "rom.sec_off": {
        "pl": "⚡ WYŁĄCZ zapłon (kluczyk OFF) i czekaj na następny komunikat...",
        "en": "⚡ Turn the ignition OFF (key out) and wait for the next message...",
    },
    "rom.sec_off_timeout": {
        "pl": "Nie wykryto wyłączenia zapłonu (ECU nadal odpowiada) — spróbuj ponownie.",
        "en": "Ignition off not detected (ECU still answers) — please try again.",
    },
    "rom.sec_on": {
        "pl": "⚡ Teraz WŁĄCZ zapłon (kluczyk ON) — nie klikaj niczego, hasło idzie "
              "automatycznie w oknie rozruchu!",
        "en": "⚡ Now turn the ignition ON — do not click anything, the password is sent "
              "automatically during ECU boot!",
    },
    "rom.sec_result": {
        "pl": "Security access po cyklu zasilania: {result}",
        "en": "Security access after power cycle: {result}",
    },
    "rom.sec_timeout": {
        "pl": "Nie wykryto włączenia zapłonu (limit 30 s) — procedura przerwana.",
        "en": "Ignition on not detected (30 s limit) — procedure aborted.",
    },
    "rom.probe_done": {
        "pl": "PROBE: {ok}/{n} komend odpowiedziało — szczegóły w logu ramek",
        "en": "PROBE: {ok}/{n} commands answered — details in the frame log",
    },
    "flash.box": {"pl": "Flash ECU (zapis mapy)", "en": "ECU flash (map write)"},
    "flash.write_btn": {"pl": "Wgraj ROM...", "en": "Flash ROM..."},
    "flash.info": {
        "pl": "Wymagany zwalidowany backup ROM (512 kB) w C:\\HVFR\\backups - przycisk aktywuje sie automatycznie.",
        "en": "A checksum-validated ROM backup (512 kB) in C:\\HVFR\\backups is required - the button enables automatically.",
    },
    "flash.pick_btn": {"pl": "Wybierz plik do wgrania...", "en": "Choose file to flash..."},
    "flash.staged_ok": {"pl": "Plik gotowy: {name} — checksuma OK", "en": "File ready: {name} — checksum OK"},
    "flash.stage_first": {"pl": "Najpierw wybierz plik do wgrania.", "en": "Choose a file to flash first."},
    "flash.pick_file": {"pl": "Wybierz plik do wgrania", "en": "Choose the file to flash"},
    "flash.read_error": {"pl": "Nie mogę odczytać pliku: {err}", "en": "Cannot read the file: {err}"},
    "flash.bad_size": {
        "pl": "Plik ma {size} B — oczekiwano 512 kB (524288 B).",
        "en": "The file has {size} B — expected 512 kB (524288 B).",
    },
    "flash.bad_checksum": {
        "pl": "Checksuma pliku jest niezgodna — wgrywanie przerwane.\n"
             "Użyj pliku z poprawną checksumą (lub napraw plik w TunerPro).",
        "en": "The file checksum does not match — flashing aborted.\n"
              "Use a file with a valid checksum (or fix the file in TunerPro).",
    },
    "flash.confirm_title": {"pl": "Flash ECU — potwierdzenie", "en": "ECU flash — confirmation"},
    "flash.confirm_text": {
        "pl": "Plik: {file}\n\n"
              "To NADPISZE soft ECU (mapy + kod)!\n\n"
              "• Przerwanie zasilania w trakcie = uszkodzony ECU\n"
              "• Czas: 20-40 min przy 10400 bps\n"
              "• Backup ROM musi być w C:\\HVFR\\backups\n\n"
              "Kontynuować?",
        "en": "File: {file}\n\n"
              "This will OVERWRITE the ECU soft (maps + code)!\n\n"
              "• Power loss during the write = a bricked ECU\n"
              "• Time: 20-40 min at 10400 bps\n"
              "• The ROM backup must be in C:\\HVFR\\backups\n\n"
              "Continue?",
    },
    "flash.final_title": {
        "pl": "Flash ECU — OSTATNIE POTWIERDZENIE",
        "en": "ECU flash — FINAL CONFIRMATION",
    },
    "flash.final_text": {
        "pl": "Upewnij się, że:\n"
              "• laptop NA BATERII (stabilne zasilanie)\n"
              "• zapłon ON przez cały proces\n"
              "• niczego nie odłączasz do końca\n\n"
              "Rozpocząć zapis?",
        "en": "Make sure that:\n"
              "• the laptop is ON BATTERY (stable power)\n"
              "• the ignition stays ON for the whole process\n"
              "• you disconnect nothing until the end\n\n"
              "Start the write?",
    },
    "flash.start_log": {"pl": "Start FLASH ECU -> {path}", "en": "FLASH ECU start -> {path}"},
    "flash.stage_init": {"pl": "inicjalizacja", "en": "init"},
    "flash.stage_erase": {"pl": "czyszczenie", "en": "erase"},
    "flash.stage_write": {"pl": "zapis", "en": "write"},
    "flash.stage_post": {"pl": "finalizacja", "en": "post-write"},
    "rom.start_log": {"pl": "Start zgrania ROM ({kb} kB) -> {path}", "en": "ROM read start ({kb} kB) -> {path}"},
    # -- scanner tab --------------------------------------------------------
    "scanner.btn": {"pl": "Skanuj tabele 0x00–0xFF", "en": "Scan tables 0x00–0xFF"},
    "scanner.box_title": {"pl": "Skaner", "en": "Scanner"},
    "scanner.empty_hint": {"pl": "puste = tabela nie istnieje w ECU", "en": "empty = the table does not exist in the ECU"},
    "scanner.unknown_ecu_hint": {
        "pl": "Tryb diagnostyczny: ECU nie ma znanej tabeli live — skan 0x00-0xFF nadal działa.",
        "en": "Diagnostic mode: the ECU has no known live table — the 0x00-0xFF scan still works.",
    },
    "scanner.sim_only": {
        "pl": "Skaner ma sens tylko na prawdziwym ECU (symulator ma 4 tabele).",
        "en": "Scanning makes sense on a real ECU only (the simulator has 4 tables).",
    },
    "scanner.empty": {
        "pl": "Brak wyników do zapisania - uruchom najpierw skan.",
        "en": "No results to save - run a scan first.",
    },
    "scanner.save_dialog": {"pl": "Zapisz wynik skanu", "en": "Save scan result"},
    "scanner.result_header": {
        "pl": "{name} v{version} — wynik skanu tabel 0x00–0xFF",
        "en": "{name} v{version} — table scan result 0x00–0xFF",
    },
    "scanner.saved_log": {"pl": "Wynik skanu zapisany: {path}", "en": "Scan result saved: {path}"},
    # -- history tab --------------------------------------------------------
    "hist.export_btn": {"pl": "Eksport sesji do pliku...", "en": "Export session to file..."},
    "hist.import_btn": {"pl": "Importuj sesję...", "en": "Import session..."},
    "hist.export_dialog": {"pl": "Zapisz sesję do pliku", "en": "Save session to file"},
    "hist.files_filter": {
        "pl": "Pliki sesji (*.hvfr);;Wszystkie pliki (*)",
        "en": "Session files (*.hvfr);;All files (*)",
    },
    "hist.exported_log": {"pl": "Sesja wyeksportowana: {path}", "en": "Session exported: {path}"},
    "hist.import_dialog": {"pl": "Wybierz plik sesji", "en": "Select a session file"},
    "hist.import_title": {"pl": "Import sesji", "en": "Session import"},
    "hist.imported_log": {"pl": "Sesja zaimportowana: {path}", "en": "Session imported: {path}"},
    "hist.support_btn": {"pl": "Pakiet diagnostyczny (ZIP)...", "en": "Diagnostics package (ZIP)..."},
    "hist.support_dialog": {"pl": "Zapisz pakiet diagnostyczny", "en": "Save diagnostics package"},
    "hist.support_title": {"pl": "Pakiet diagnostyczny", "en": "Diagnostics package"},
    "hist.supported_log": {"pl": "Pakiet diagnostyczny zapisany: {path}", "en": "Diagnostics package saved: {path}"},
    "hist.support_done": {
        "pl": "Pakiet gotowy: {path}\n\n"
              "sesje: {s} · probki: {n} · skany: {sc} · logi: {fr}\n\n"
              "DODAJ recznie: zdjecie etykiety ECU (+ opcjonalnie .bin)\n"
              "i wyslij calosc do autora: sylwek.kajor@gmail.com",
        "en": "Package ready: {path}\n\n"
              "sessions: {s} · samples: {n} · scans: {sc} · logs: {fr}\n\n"
              "ADD manually: ECU label photo (+ optional .bin)\n"
              "and send everything to the author: sylwek.kajor@gmail.com",
    },
    "hist.import_done": {
        "pl": "Zaimportowano sesję #{sid} ({n} próbek).\nWybierz ją na liście Historii i kliknij Odtwórz.",
        "en": "Imported session #{sid} ({n} samples).\nSelect it in History and click Replay.",
    },
    "hist.play": {"pl": "▶ Odtwórz", "en": "▶ Replay"},
    "hist.stop": {"pl": "⏹ Stop", "en": "⏹ Stop"},
    "hist.db_label": {"pl": "baza: {path}", "en": "DB: {path}"},
    "hist.ongoing": {"pl": "(trwa)", "en": "(ongoing)"},
    "hist.samples": {"pl": "próbek: {n}", "en": "samples: {n}"},
    "hist.db_unavailable": {"pl": "baza niedostępna: {err}", "en": "DB unavailable: {err}"},
    "hist.export_title": {"pl": "Eksport", "en": "Export"},
    "hist.select_session": {"pl": "Wybierz sesję z listy.", "en": "Select a session from the list."},
    "hist.choose_dir": {
        "pl": "Wybierz folder na eksport sesji",
        "en": "Choose a folder for the session export",
    },
    "hist.export_done": {"pl": "Eksport zakończony", "en": "Export finished"},
    "hist.export_summary": {
        "pl": "Folder: {dir}\n\n"
              "telemetria.csv: {rows} wierszy\n"
              "dtc_zdarzenia.csv: {events} zdarzeń\n"
              "tabele_surowe.csv: {tables} tabel\n"
              "meta.json: informacje o sesji",
        "en": "Folder: {dir}\n\n"
              "telemetria.csv: {rows} rows\n"
              "dtc_zdarzenia.csv: {events} events\n"
              "tabele_surowe.csv: {tables} tables\n"
              "meta.json: session info",
    },
    # -- replay -------------------------------------------------------------
    "replay.box_title": {"pl": "Odtwarzanie", "en": "Replay"},
    "replay.pause": {"pl": "⏸ Pauza", "en": "⏸ Pause"},
    "replay.resume": {"pl": "▶ Wznów", "en": "▶ Resume"},
    "replay.stop": {"pl": "⏹ Zakończ", "en": "⏹ End"},
    "replay.finished": {
        "pl": "Odtwarzanie osiągnęło koniec ({n} próbek) — przewijaj paskiem, Zakończ czyści wykresy",
        "en": "Replay reached the end ({n} samples) — scrub with the bar, End clears the charts",
    },
    "replay.disconnect_first": {
        "pl": "Najpierw się rozłącz - odtwarzanie działa offline.",
        "en": "Disconnect first - replay works offline.",
    },
    "replay.select_session": {
        "pl": "Wybierz sesję z listy (i kliknij Odśwież).",
        "en": "Select a session from the list (and click Refresh).",
    },
    "replay.too_few": {
        "pl": "Ta sesja ma za mało próbek do odtworzenia.",
        "en": "This session has too few samples to replay.",
    },
    "replay.status": {
        "pl": "Odtwarzanie sesji #{sid} - próbka {idx}/{n} (prędkość zapisu)",
        "en": "Replaying session #{sid} - sample {idx}/{n} (recording speed)",
    },
    "replay.status_tick": {
        "pl": "Odtwarzanie sesji #{sid} - próbka {idx}/{n}",
        "en": "Replaying session #{sid} - sample {idx}/{n}",
    },
    "replay.stopped": {
        "pl": "Odtwarzanie zatrzymane (odtworzono {n} próbek).",
        "en": "Replay stopped ({n} samples played).",
    },
    # -- log panel ----------------------------------------------------------
    "log.box": {"pl": "Log ramek i zdarzeń", "en": "Frame & event log"},
    "log.save_btn": {"pl": "Zapisz log...", "en": "Save log..."},
    "log.clear_btn": {"pl": "Wyczyść", "en": "Clear"},
    "log.save_dialog": {"pl": "Zapisz log ramek", "en": "Save frame log"},
    "log.log_header": {
        "pl": "{name} v{version} — log ramek i zdarzeń",
        "en": "{name} v{version} — frame & event log",
    },
    "log.saved_log": {"pl": "Log zapisany: {path}", "en": "Log saved: {path}"},
    # -- worker messages ----------------------------------------------------
    "w.db_unavailable": {
        "pl": "baza sesji niedostępna ({err}) - nagrywanie wyłączone",
        "en": "session DB unavailable ({err}) - recording disabled",
    },
    "w.frame_log_unavailable": {
        "pl": "log ramek niedostępny ({err})",
        "en": "frame log unavailable ({err})",
    },
    "w.ecu_silent": {
        "pl": "error: ECU milczy po 12 próbach - czy zapłon jest ON? "
              "Kliknij Połącz, aby spróbować ponownie. Bez kabla/ECU: "
              "wybierz SYMULATOR z listy portów.",
        "en": "error: ECU silent after 12 attempts - is the ignition ON? "
              "Click Connect to try again. Without cable/ECU: pick SYMULATOR in the port list.",
    },
    "w.session_line": {
        "pl": "sesja #{sid} | soft ECU: {ver} | baza: {db} | log ramek: {log}",
        "en": "session #{sid} | ECU soft: {ver} | DB: {db} | frame log: {log}",
    },
    "w.session_start_failed": {
        "pl": "start sesji nieudany: {err}",
        "en": "session start failed: {err}",
    },
    "w.ecu_awake": {"pl": "ECU wybudzony, tryb diagnostyczny OK", "en": "ECU awake, diagnostic mode OK"},
    "w.ecu_no_response": {
        "pl": "error: ECU nie odpowiada (wake/init)",
        "en": "error: ECU does not respond (wake/init)",
    },
    "w.session_broken": {
        "pl": "sesja przerwana ({err}) - ponowne wybudzanie",
        "en": "session dropped ({err}) - waking up again",
    },
    "w.error_generic": {"pl": "błąd: {err}", "en": "error: {err}"},
    "w.dtc_error": {"pl": "DTC error: {err}", "en": "DTC error: {err}"},
    "w.auto_scan_skip": {
        "pl": "auto-skan: pełny skan tego ECU już w bazie - pomijam (użyj przycisku, by powtórzyć)",
        "en": "auto-scan: a full scan of this ECU is already in the DB - skipping (use the button to repeat)",
    },
    "w.auto_scan_progress": {
        "pl": "auto-skan: sprawdzam {n} tabel (live pauzuje ~1 min)...",
        "en": "auto-scan: checking {n} tables (live paused for ~1 min)...",
    },
    "w.auto_scan_done": {
        "pl": "auto-skan zakończony: {n} tabel z danymi "
              "(wynik: {base}.json / .txt; pełny obraz w bazie)",
        "en": "auto-scan finished: {n} tables with data "
              "(result: {base}.json / .txt; full picture in the DB)",
    },
    "w.auto_scan_failed": {"pl": "auto-skan nieudany: {err}", "en": "auto-scan failed: {err}"},
    "w.scan_error": {"pl": "BŁĄD skanera: {err}", "en": "SCANNER ERROR: {err}"},
    "w.scan_done": {
        "pl": "Skaner: {n}/{total} tabel z danymi -> {base}.json / .txt",
        "en": "Scanner: {n}/{total} tables with data -> {base}.json / .txt",
    },
    "w.flash_rejected": {
        "pl": "ZAPIS ODRZUCONY: napięcie instalacji {v} V < {min_v} V — podłącz ładowarkę i spróbuj ponownie",
        "en": "WRITE REJECTED: system voltage {v} V < {min_v} V — connect a charger and try again",
    },
    "w.flash_ok": {
        "pl": "FLASH OK: {blocks} bloków w {sec} s | "
              "checksuma pliku: {cs} | weryfikacja head/tail: {verify}",
        "en": "FLASH OK: {blocks} blocks in {sec} s | "
              "file checksum: {cs} | head/tail verify: {verify}",
    },
    "w.flash_error": {"pl": "BŁĄD FLASH: {err}", "en": "FLASH ERROR: {err}"},
    "w.rom_aborted": {
        "pl": "Zgranie ROM PRZERWANE po {bytes} B ({sec} s) - plik częściowy: {path}",
        "en": "ROM read ABORTED after {bytes} B ({sec} s) - partial file: {path}",
    },
    "w.rom_ok": {
        "pl": "ROM zgrany: {bytes} B w {sec} s -> {path} | "
              "checksuma: {cs} (zapisana 0x{stored:02X}, wyliczona 0x{computed:02X})",
        "en": "ROM read: {bytes} B in {sec} s -> {path} | "
              "checksum: {cs} (stored 0x{stored:02X}, computed 0x{computed:02X})",
    },
    "w.rom_detected": {
        "pl": " | rozmiar wykryty automatycznie: {kb} kB",
        "en": " | size auto-detected: {kb} kB",
    },
    "w.rom_error": {"pl": "BŁĄD zgrania ROM: {err}", "en": "ROM read ERROR: {err}"},
    "w.cs_ok": {"pl": "OK", "en": "OK"},
    "w.cs_bad": {"pl": "NIEZGODNA!", "en": "MISMATCH!"},
    "w.cs_fixed": {"pl": "naprawiana", "en": "fixed"},
    # markers used by the GUI to classify worker summaries
    "marker.error": {"pl": "BŁĄD", "en": "ERROR"},
    "marker.aborted": {"pl": "PRZERWANE", "en": "ABORTED"},
    "marker.badsum": {"pl": "NIEZGODNA", "en": "MISMATCH"},
    "marker.rejected": {"pl": "ODRZUCONY", "en": "REJECTED"},
    "marker.flash_error": {"pl": "BŁĄD FLASH", "en": "FLASH ERROR"},
    "marker.rom_error": {"pl": "BŁĄD zgrania ROM", "en": "ROM read ERROR"},
    # -- full session text log (port of Android FullLog) --------------------
    "fulllog.title": {
        "pl": "Honda Diagnostic Tool v{version} - pełny log sesji",
        "en": "Honda Diagnostic Tool v{version} - full session log",
    },
    "fulllog.generated": {"pl": "Wygenerowano: {ts}", "en": "Generated: {ts}"},
    "fulllog.session": {"pl": "Sesja: #{id}", "en": "Session: #{id}"},
    "fulllog.label": {"pl": "Etykieta: {label}", "en": "Label: {label}"},
    "fulllog.ecm": {"pl": "ECM ID: {ecm}", "en": "ECM ID: {ecm}"},
    "fulllog.started": {"pl": "Rozpoczęto: {ts}", "en": "Started: {ts}"},
    "fulllog.ended": {"pl": "Zakończono: {ts}", "en": "Ended: {ts}"},
    "fulllog.ongoing": {"pl": "(trwa)", "en": "(ongoing)"},
    "fulllog.samples_count": {"pl": "Próbki: {n}", "en": "Samples: {n}"},
    "fulllog.dtc_count": {"pl": "Zdarzenia DTC: {n}", "en": "DTC events: {n}"},
    "fulllog.dtc_header": {"pl": "ZDARZENIA DTC:", "en": "DTC EVENTS:"},
    "fulllog.none": {"pl": "(brak)", "en": "(none)"},
    "fulllog.read_none": {
        "pl": "[{ts}] ODCZYT: brak zapisanych błędów",
        "en": "[{ts}] READ: no stored faults",
    },
    "fulllog.read_codes": {
        "pl": "[{ts}] ODCZYT - kody błędów ({n}):",
        "en": "[{ts}] READ - fault codes ({n}):",
    },
    "fulllog.no_codes": {"pl": "brak", "en": "none"},
    "fulllog.samples_header": {"pl": "PRÓBKI ({n}):", "en": "SAMPLES ({n}):"},
    "fulllog.share_title": {
        "pl": "Pełny log sesji #{id}",
        "en": "Full session log #{id}",
    },
    "fulllog.share_text": {
        "pl": "Honda Diagnostic Tool - pełny log sesji #{id}",
        "en": "Honda Diagnostic Tool - full session log #{id}",
    },
    "fulllog.saved_log": {
        "pl": "Pełny log sesji zapisany: {path}",
        "en": "Full session log saved: {path}",
    },
    "fulllog.save_error": {
        "pl": "Nie udało się utworzyć pełnego logu: {err}",
        "en": "Could not create the full log: {err}",
    },
    # -- diagnostic log dialog (port of Android AppLogDialog) ---------------
    "menu.app_log": {"pl": "&Log diagnostyczny...", "en": "&Diagnostic log..."},
    "log.diag_btn": {"pl": "Log diagnostyczny...", "en": "Diagnostic log..."},
    "applog.title": {"pl": "Log diagnostyczny", "en": "Diagnostic log"},
    "applog.send_btn": {"pl": "Wyślij na serwer", "en": "Send to server"},
    "applog.sending": {"pl": "Wysyłam log na serwer...", "en": "Sending the log to the server..."},
    "applog.copy_btn": {"pl": "Kopiuj", "en": "Copy"},
    "applog.save_btn": {"pl": "Zapisz...", "en": "Save..."},
    "applog.share_btn": {"pl": "Udostępnij...", "en": "Share..."},
    "applog.clear_btn": {"pl": "Wyczyść log", "en": "Clear log"},
    "applog.clear_session_btn": {"pl": "Wyczyść log sesji", "en": "Clear session log"},
    "applog.close": {"pl": "Zamknij", "en": "Close"},
    "applog.empty": {"pl": "(brak wpisów w logu)", "en": "(no log entries)"},
    "applog.upload_ok": {"pl": "Wysłano na serwer pomyślnie ✓", "en": "Sent to the server successfully ✓"},
    "applog.upload_http_err": {"pl": "Błąd serwera HTTP {code}", "en": "Server error HTTP {code}"},
    "applog.upload_err": {"pl": "Błąd wysyłania: {err}", "en": "Send error: {err}"},
    "applog.copied": {"pl": "Log skopiowany do schowka.", "en": "Log copied to the clipboard."},
    "applog.save_dialog": {"pl": "Zapisz log diagnostyczny", "en": "Save diagnostic log"},
    "applog.saved": {"pl": "Log zapisany: {path}", "en": "Log saved: {path}"},
    "applog.cleared": {"pl": "Log wyczyszczony.", "en": "Log cleared."},
    "applog.session_cleared": {"pl": "Log sesji wyczyszczony.", "en": "Session log cleared."},
    "applog.hdr_appid": {"pl": "APP-ID: {id}", "en": "APP-ID: {id}"},
    "applog.hdr_version": {
        "pl": "Wersja: {version} (Windows)",
        "en": "Version: {version} (Windows)",
    },
    "applog.hdr_sent": {"pl": "Wysłano: {ts}", "en": "Sent: {ts}"},
    "applog.session_title": {
        "pl": "Log komunikacji - sesja #{id}",
        "en": "Communication log - session #{id}",
    },
    "applog.session_empty": {
        "pl": "(brak wpisu logu komunikacji dla tej sesji)",
        "en": "(no communication log entries for this session)",
    },
    "applog.comm_context": {
        "pl": "Log komunikacji (USB / K-Line) Honda Diagnostic Tool",
        "en": "Communication log (USB / K-Line) of Honda Diagnostic Tool",
    },
    # -- updates window (port of Android Aktualizacje dialog) ----------------
    "upd.dialog_title_available": {"pl": "Dostępna aktualizacja", "en": "Update available"},
    "upd.dialog_title": {"pl": "Aktualizacje", "en": "Updates"},
    "upd.installed_version": {
        "pl": "Zainstalowana wersja: {version}",
        "en": "Installed version: {version}",
    },
    "upd.check_btn": {"pl": "Sprawdź aktualizacje", "en": "Check for updates"},
    "upd.check_btn_busy": {"pl": "Sprawdzam...", "en": "Checking..."},
    "upd.download_btn": {"pl": "Pobierz {version}", "en": "Download {version}"},
    "upd.download_btn_busy": {"pl": "Pobieram...", "en": "Downloading..."},
    "upd.install_btn": {"pl": "Zainstaluj {version}", "en": "Install {version}"},
    "upd.skip_state": {
        "pl": "Ta wersja została pominięta - przy starcie nie będzie już proponowana.",
        "en": "This version was skipped - it will not be offered at startup again.",
    },
    "upd.source": {
        "pl": "Źródło: {url} (weryfikacja SHA-256).",
        "en": "Source: {url} (SHA-256 verification).",
    },
    "upd.close": {"pl": "Zamknij", "en": "Close"},
    "upd.check_err_status": {
        "pl": "Błąd sprawdzania: {err}",
        "en": "Check error: {err}",
    },
    "upd.downloading_ver": {"pl": "Pobieram {version}...", "en": "Downloading {version}..."},
    "upd.downloading_pct": {
        "pl": "Pobieranie {pct}% ({done} / {total} MB)",
        "en": "Downloading {pct}% ({done} / {total} MB)",
    },
    "upd.downloaded_status": {
        "pl": "Pobrano wersję {version}.",
        "en": "Version {version} downloaded.",
    },
    "upd.download_err_status": {
        "pl": "Błąd pobierania: {err}",
        "en": "Download error: {err}",
    },
    "upd.skipped_log": {"pl": "Pominięto wersję {version}.", "en": "Skipped version {version}."},
    # -- worker: link state, grace period, auto-reconnect --------------------
    "st.link_lost": {
        "pl": "ECU nie odpowiada (zapłon OFF?)",
        "en": "ECU not responding (ignition OFF?)",
    },
    "st.session_saved_timeout": {
        "pl": "ECU nie odpowiada (zapłon OFF lub kabel) - sesja zapisana",
        "en": "ECU not responding (ignition OFF or cable) - session saved",
    },
    "st.autoconnect_wait": {
        "pl": "Czekam na ECU (autoconnect)...",
        "en": "Waiting for ECU (autoconnect)...",
    },
    "st.grace_resumed": {
        "pl": "połączono ponownie z ECU",
        "en": "reconnected to ECU",
    },
    "w.grace_lost": {
        "pl": "Brak danych z ECU ponad {sec} s - auto-rozłączenie",
        "en": "No data from ECU for over {sec} s - auto-disconnect",
    },
    "w.grace_link_lost": {
        "pl": "ECU nie odpowiada (zapłon OFF?)",
        "en": "ECU not responding (ignition OFF?)",
    },
    # -- session history window (port of Android HistoryDialog) -------------
    "hist.open_btn": {"pl": "Historia sesji...", "en": "Session history..."},
    "hist.dialog_title": {"pl": "Historia sesji", "en": "Session history"},
    "hist.dialog_import": {"pl": "Importuj", "en": "Import"},
    "hist.dialog_close": {"pl": "Zamknij", "en": "Close"},
    "hist.empty": {
        "pl": "Brak zapisanych sesji.\nSesje zapisują się automatycznie po połączeniu z motocyklem lub symulatorem.",
        "en": "No saved sessions.\nSessions are recorded automatically when connected to the bike or the simulator.",
    },
    "hist.session_word": {"pl": "Sesja", "en": "Session"},
    "hist.row_samples": {"pl": "Próbki: {n}", "en": "Samples: {n}"},
    "hist.row_dtc": {"pl": "Błędy DTC: {n}", "en": "DTC faults: {n}"},
    "hist.row_replay": {"pl": "▶ Odtwórz", "en": "▶ Replay"},
    "hist.row_summary": {"pl": "Podsumowanie", "en": "Summary"},
    "hist.row_log": {"pl": "Log", "en": "Log"},
    "hist.row_delete": {"pl": "🗑", "en": "🗑"},
    "hist.row_share": {"pl": "Udostępnij", "en": "Share"},
    "hist.row_full_log": {"pl": "Log sesji", "en": "Session log"},
    "hist.row_delete_tip": {"pl": "Usuń sesję", "en": "Delete session"},
    "hist.delete_confirm_title": {"pl": "Usunąć sesję?", "en": "Delete session?"},
    "hist.delete_confirm_text": {
        "pl": "Sesja #{id} ({started}, próbki: {n}) zostanie nieodwracalnie usunięta z dysku, razem z logiem tekstowym.",
        "en": "Session #{id} ({started}, samples: {n}) will be irreversibly deleted from disk, together with its text log.",
    },
    "hist.delete_btn": {"pl": "Usuń", "en": "Delete"},
    "hist.deleted": {"pl": "Usunięto sesję #{id}.", "en": "Session #{id} deleted."},
    "hist.delete_fail": {
        "pl": "Nie udało się usunąć sesji #{id}.",
        "en": "Could not delete session #{id}.",
    },
    "hist.load_fail": {
        "pl": "Nie udało się wczytać sesji #{id}.",
        "en": "Could not load session #{id}.",
    },
    "hist.imported_session": {
        "pl": "Zaimportowano sesję #{id} ({n} próbek).",
        "en": "Imported session #{id} ({n} samples).",
    },
    "hist.imported_fail": {
        "pl": "Nie udało się zaimportować sesji: {err}",
        "en": "Could not import the session: {err}",
    },
    "hist.share_session_dialog": {"pl": "Udostępnij sesję (.hvfr)", "en": "Share session (.hvfr)"},
    "hist.share_session_done": {
        "pl": "Sesja #{id} zapisana: {path}\nŚcieżka skopiowana do schowka.",
        "en": "Session #{id} saved: {path}\nPath copied to the clipboard.",
    },
    "hist.share_full_log_dialog": {"pl": "Udostępnij pełny log sesji", "en": "Share full session log"},
    "hist.share_full_log_done": {
        "pl": "Pełny log sesji #{id} zapisany: {path}\nŚcieżka skopiowana do schowka.",
        "en": "Full session log #{id} saved: {path}\nPath copied to the clipboard.",
    },
    "hist.share_fail": {
        "pl": "Nie udało się udostępnić: {err}",
        "en": "Could not share: {err}",
    },
    "hist.full_log_fail": {
        "pl": "Nie udało się utworzyć pełnego logu.",
        "en": "Could not create the full log.",
    },
    "hist.done_log": {"pl": "Sesja #{id}: {what}", "en": "Session #{id}: {what}"},
    "hist.replay_stop_first": {
        "pl": "Rozłącz się przed odtworzeniem sesji.",
        "en": "Disconnect before replaying a session.",
    },
    "applog.ctx_selected": {"pl": "wybrana sesja #{id}", "en": "selected session #{id}"},
    "applog.ctx_replay": {"pl": "sesja z historii #{id}", "en": "history session #{id}"},
    "applog.ctx_live": {"pl": "bieżąca sesja #{id}", "en": "current session #{id}"},
    "applog.ctx_last": {"pl": "ostatnia sesja #{id}", "en": "last session #{id}"},
    "applog.ctx_all": {"pl": "cała aplikacja — brak sesji", "en": "whole app - no session"},
    "applog.ctx_range": {"pl": "{started} → {ended}", "en": "{started} → {ended}"},
    "applog.uploading_session": {"pl": "Wysyłam log sesji...", "en": "Sending the session log..."},
    # -- ride summary window (port of Android SummaryDialog) -----------------
    "summary.title": {"pl": "Podsumowanie sesji #{id}", "en": "Session summary #{id}"},
    "summary.close": {"pl": "Zamknij", "en": "Close"},
    "summary.fullscreen_btn": {"pl": "⛶ Pełny ekran", "en": "⛶ Full screen"},
    "summary.restore_btn": {"pl": "🗗 Okno", "en": "🗗 Window"},
    "summary.fullscreen_tip": {
        "pl": "Powiększ okno podsumowania na pełny ekran (F11)",
        "en": "Expand the summary window to full screen (F11)",
    },
    "summary.meta_line": {
        "pl": "{label} · {started} → {ended}",
        "en": "{label} · {started} → {ended}",
    },
    "summary.session_word": {"pl": "Sesja", "en": "Session"},
    "summary.ongoing": {"pl": "(w toku)", "en": "(ongoing)"},
    "summary.no_samples": {"pl": "Brak próbek w tej sesji.", "en": "No samples in this session."},
    "summary.hint": {
        "pl": "Kliknij nazwę wartości, aby zobaczyć wykres (krzywa w czasie i rozkład).",
        "en": "Click a value name to show its chart (time curve and distribution).",
    },
    "summary.avg_speed": {"pl": "Prędkość średnia", "en": "Average speed"},
    "summary.max_speed": {"pl": "Prędkość maksymalna", "en": "Maximum speed"},
    "summary.avg_rpm": {"pl": "RPM średnie", "en": "Average RPM"},
    "summary.max_rpm": {"pl": "RPM maksymalne", "en": "Maximum RPM"},
    "summary.avg_fuel": {"pl": "Średnie spalanie", "en": "Average fuel"},
    "summary.max_fuel": {"pl": "Spalanie maksymalne", "en": "Maximum fuel"},
    "summary.avg_tps": {"pl": "TPS średnie", "en": "Average TPS"},
    "summary.max_tps": {"pl": "TPS maksymalne", "en": "Maximum TPS"},
    "summary.distance": {"pl": "Przejechany dystans", "en": "Distance travelled"},
    "summary.duration": {"pl": "Czas przejazdu", "en": "Ride time"},
    "summary.max_accel": {"pl": "Przyspieszenie maksymalne", "en": "Maximum acceleration"},
    "summary.chart_speed": {"pl": "Prędkość", "en": "Speed"},
    "summary.chart_rpm": {"pl": "RPM", "en": "RPM"},
    "summary.chart_fuel": {"pl": "Spalanie", "en": "Fuel"},
    "summary.chart_tps": {"pl": "TPS", "en": "TPS"},
    "summary.chart_accel": {"pl": "Przyspieszenie", "en": "Acceleration"},
    "summary.unit_rpm": {"pl": "obr/min", "en": "RPM"},
    "summary.unit_kmh": {"pl": "km/h", "en": "km/h"},
    "summary.unit_km": {"pl": "km", "en": "km"},
    "summary.unit_lh": {"pl": "L/h", "en": "L/h"},
    "summary.unit_l100": {"pl": "L/100 km", "en": "L/100 km"},
    "summary.unit_pct": {"pl": "%", "en": "%"},
    "summary.unit_ms2": {"pl": "m/s²", "en": "m/s²"},
    "summary.spread_line": {
        "pl": "min {min} · Q1 {q1} · mediana {med} · Q3 {q3} · max {max} · średnia {avg}",
        "en": "min {min} · Q1 {q1} · median {med} · Q3 {q3} · max {max} · mean {avg}",
    },
    # -- live chart parity: left axis selector, pause/step -------------------
    "chart.ch1_label": {"pl": "Lewa oś:", "en": "Left axis:"},
    "chart.step_prev": {"pl": "◀", "en": "◀"},
    "chart.step_next": {"pl": "▶", "en": "▶"},
    "chart.step_prev_tip": {"pl": "Krok wstecz (pauza)", "en": "Step back (pauses)"},
    "chart.step_next_tip": {"pl": "Krok naprzód (pauza)", "en": "Step forward (pauses)"},
    "chart.buffer_label": {"pl": "Bufor:", "en": "Buffer:"},
    # -- Android cockpit trip-counter zeroing (0.9.133) ----------------------
    "cockpit.reset_distance": {"pl": "Zerowanie dystansu", "en": "Reset distance"},
    "cockpit.reset_avg_speed": {"pl": "Zerowanie średniej prędkości", "en": "Reset average speed"},
    "cockpit.reset_avg_fuel": {"pl": "Zerowanie średniego spalania", "en": "Reset average fuel"},
    "cockpit.reset_confirm": {
        "pl": "Wyzerować od tego momentu i liczyć od nowa?",
        "en": "Zero this counter from this moment and count it again?",
    },
    "cockpit.reset_ok": {"pl": "Wyzeruj", "en": "Zero"},
    "cockpit.ride_summary": {"pl": "Podsumowanie jazdy", "en": "Ride summary"},
    "cockpit.tile_avg": {"pl": "ŚR.", "en": "AVG."},
    "cockpit.tile_max": {"pl": "MAKS.", "en": "MAX."},
    "cockpit.tile_total": {"pl": "RAZEM", "en": "TOTAL"},
    "cockpit.tile_max_decel": {"pl": "Opóźnienie maksymalne", "en": "Maximum deceleration"},
}


def get_language() -> str:
    """Return the currently selected language code ("pl" / "en")."""
    return _current


def set_language(lang: str) -> bool:
    """Switch the current language. Returns False for an unsupported code."""
    global _current
    if lang in SUPPORTED:
        _current = lang
        return True
    return False


def tr(key: str, **fmt) -> str:
    """Translate `key` in the current language, optionally .format()-ing it.

    Unknown keys return the key itself (never crashes the UI).
    """
    entry = STRINGS.get(key)
    if entry is None:
        return key
    text = entry.get(_current) or entry.get(DEFAULT_LANGUAGE) or key
    if fmt:
        try:
            return text.format(**fmt)
        except (KeyError, IndexError, ValueError):
            return text
    return text


def config_path() -> Path:
    """Location of the user config (same base dir as the sessions DB)."""
    base = os.environ.get("LOCALAPPDATA") or os.path.expanduser("~")
    return Path(base) / "HVFR" / "config.json"


def _detect_system_language() -> str:
    raw = ""
    try:
        raw = locale.getlocale()[0] or ""
    except (ValueError, OSError):
        pass
    raw = raw.lower()
    if raw.startswith(("pl", "polish")):
        return "pl"
    if raw.startswith(("en", "english")):
        return "en"
    return DEFAULT_LANGUAGE


def load_saved_language(path: str | Path | None = None) -> str:
    """Language from the config file; falls back to the system/default one."""
    cfg_file = Path(path) if path is not None else config_path()
    if cfg_file.exists():
        try:
            data = json.loads(cfg_file.read_text(encoding="utf-8"))
            lang = str(data.get("language", ""))
            if lang in SUPPORTED:
                return lang
        except (ValueError, OSError):
            pass  # broken config must never break startup
    return _detect_system_language()


def save_language(lang: str, path: str | Path | None = None) -> None:
    """Persist the language choice for the next start (best effort)."""
    cfg_file = Path(path) if path is not None else config_path()
    try:
        cfg_file.parent.mkdir(parents=True, exist_ok=True)
        data = {}
        if cfg_file.exists():
            try:
                data = json.loads(cfg_file.read_text(encoding="utf-8"))
            except (ValueError, OSError):
                data = {}
        data["language"] = lang if lang in SUPPORTED else DEFAULT_LANGUAGE
        cfg_file.write_text(json.dumps(data, indent=1), encoding="utf-8")
    except OSError:
        pass  # read-only install locations must not crash the app
