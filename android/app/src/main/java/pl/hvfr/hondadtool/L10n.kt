package pl.hvfr.hondadtool

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Lightweight i18n for the Android GUI (Polish / English), mirroring the
 * Windows app (i18n.py) wording.
 *
 * Design: Polish source strings are used as keys — [tr] returns the English
 * translation when English is selected, otherwise the key itself. Unknown keys
 * return the key, so a missing entry never breaks the UI. Parameterised
 * messages use the helper functions below.
 *
 * The language is a Compose snapshot state: changing it recomposes every
 * composable that reads [tr] (live switch, no restart needed).
 */
object L10n {
    var lang: String by mutableStateOf("pl") // "pl" | "en"

    val isEn: Boolean get() = lang == "en"

    fun tr(s: String): String = if (isEn) EN[s] ?: s else s

    // -- parameterised messages ---------------------------------------------

    fun err(msg: String) = if (isEn) "ERROR: $msg" else "BŁĄD: $msg"
    fun dtcErr(msg: String) = if (isEn) "DTC ERROR: $msg" else "BŁĄD DTC: $msg"

    fun connecting(sim: Boolean) =
        if (isEn) (if (sim) "connecting to simulator..." else "connecting USB...")
        else (if (sim) "łączę z symulatorem..." else "łączę USB...")

    fun connectedStatus(sim: Boolean, table: Int?, bt: Boolean = false, wifi: Boolean = false): String {
        val via = when {
            sim -> "SYMULATOR"
            wifi -> "WI-FI"
            bt -> "BLUETOOTH"
            else -> "USB"
        }
        return if (table == null) {
            if (isEn) "connected ($via, diagnostic mode — no known live table; open Table scanner)"
            else "połączono ($via, tryb diagnostyczny — brak znanej tabeli live; otwórz Skaner tabel)"
        } else if (isEn) "connected ($via, table 0x%02X)".format(table)
        else "połączono ($via, tabela 0x%02X)".format(table)
    }

    fun sessionSaved(id: Long, n: Int) =
        if (isEn) "Session #$id saved ($n samples)" else "Zapisano sesję #$id ($n próbek)"

    fun replayStatus(id: Long, paused: Boolean) =
        if (isEn) "replaying session #$id" + if (paused) " (paused)" else ""
        else "odtwarzanie sesji #$id" + if (paused) " (pauza)" else ""

    fun dtcReadResult(n: Int) =
        if (isEn) "DTC read: $n" else "DTC odczytane: $n"

    fun romStart(kb: Int) =
        if (isEn) "Starting read of $kb kB..." else "Rozpoczynam odczyt $kb kB..."

    fun romProgress(done: Int, total: Int, pct: Int, eta: Int) =
        if (isEn) "Read $done of $total B ($pct%) • ETA: ${eta / 60}m ${eta % 60}s"
        else "Odczytano $done z $total B ($pct%) • ETA: ${eta / 60}m ${eta % 60}s"

    fun romDone(path: String, sec: Double, csText: String) =
        if (isEn) "ROM saved to $path (%.0f s). $csText".format(sec)
        else "Zgrano ROM do $path (%.0f s). $csText".format(sec)

    fun romAborted(bytes: Int) =
        if (isEn) "Read aborted by the user ($bytes B)" else "Odczyt przerwany przez użytkownika ($bytes B)"

    fun csOk(stored: Int) =
        if (isEn) "Checksum 0x%02X — MATCH ✓".format(stored)
        else "Suma kontrolna 0x%02X — ZGODNA ✓".format(stored)

    fun csBad(stored: Int, computed: Int) =
        if (isEn) "CHECKSUM ERROR: stored 0x%02X, computed 0x%02X".format(stored, computed)
        else "BŁĄD sumy kontrolnej: zapisana 0x%02X, obliczona 0x%02X".format(stored, computed)

    fun romOkTitle() = tr("Odczyt ROM — wszystko OK ✓")
    fun romCsTitle() = tr("Odczyt ROM — problem z sumą kontrolną")
    fun romSaveTitle() = tr("Odczyt ROM — problem z zapisem kopii")
    fun romErrTitle() = tr("Odczyt ROM — BŁĄD")
    fun romAbortTitle() = tr("Odczyt ROM przerwany")

    fun romOkMsg(file: String, bytes: Int, kb: Int, sec: Double, csText: String, copyErr: String?) =
        if (isEn) buildString {
            append("All OK — the ROM was read correctly.\n\n")
            append("File: $file\n")
            append("Size: $bytes B ($kb kB)\n")
            append("Time: %.0f s\n".format(sec))
            append(csText)
            if (copyErr != null) append("\n\nFailed to copy to Downloads: $copyErr")
        } else buildString {
            append("Wszystko OK — ROM zgrany poprawnie.\n\n")
            append("Plik: $file\n")
            append("Rozmiar: $bytes B ($kb kB)\n")
            append("Czas: %.0f s\n".format(sec))
            append(csText)
            if (copyErr != null) append("\n\nNie udało się zapisać kopii w Pobranych: $copyErr")
        }

    fun romCsFailMsg(file: String, bytes: Int, kb: Int, sec: Double, csText: String, copyErr: String?) =
        if (isEn) buildString {
            append("The ROM was read, but the checksum DOES NOT match.\n\n")
            append("File: $file\n")
            append("Size: $bytes B ($kb kB)\n")
            append("Time: %.0f s\n".format(sec))
            append(csText)
            if (copyErr != null) append("\n\nFailed to copy to Downloads: $copyErr")
        } else buildString {
            append("ROM zgrany, ale suma kontrolna NIE zgadza się.\n\n")
            append("Plik: $file\n")
            append("Rozmiar: $bytes B ($kb kB)\n")
            append("Czas: %.0f s\n".format(sec))
            append(csText)
            if (copyErr != null) append("\n\nNie udało się zapisać kopii w Pobranych: $copyErr")
        }

    fun romAbortMsg(bytes: Int, total: Int, sec: Double, extra: String) =
        if (isEn) "The read was aborted by the user.\n\nRead: $bytes of $total B\nTime: %.0f s$extra".format(sec)
        else "Odczyt został przerwany przez użytkownika.\n\nOdczytano: $bytes z $total B\nCzas: %.0f s$extra".format(sec)

    fun romErrMsg(reason: String) =
        if (isEn) "The ROM read failed.\n\nReason: $reason" else "Nie udało się zgrać pamięci ROM.\n\nPowód: $reason"

    fun romAbortProcMsg() = tr("Błąd procedury odczytu ROM.")

    fun flashOk(blocks: Int, sec: Double) =
        if (isEn) "Success! %d blocks written in %.0f s.".format(blocks, sec)
        else "Sukces! Zapisano $blocks bloków w %.0f s.".format(sec)

    fun flashStage(blocks: Int, total: Int, pct: Int, eta: Int) =
        if (isEn) "Block $blocks of $total ($pct%) • ETA: $eta s"
        else "Zapis bloku $blocks z $total ($pct%) • ETA: $eta s"

    fun eraseWait(sec: Int) =
        if (isEn) "Erase: waiting $sec s..." else "Kasowanie: czekam $sec s..."

    fun installedVersion(v: String) =
        if (isEn) "Installed version: $v" else "Zainstalowana wersja: $v"

    fun updLatest(v: String) =
        if (isEn) "You have the latest version ($v)." else "Masz najnowszą wersję ($v)."

    fun updAvailable(new: String, current: String) =
        if (isEn) "Version $new is available (you have $current)." else "Dostępna wersja $new (masz $current)."

    fun updDownloading(v: String) =
        if (isEn) "Downloading $v..." else "Pobieram $v..."

    fun updDownloadingPct(p: Int, doneMb: Int, totalMb: Int) =
        if (isEn) "Downloading $p%" + if (totalMb > 0) " ($doneMb / $totalMb MB)" else ""
        else "Pobieranie $p%" + if (totalMb > 0) " ($doneMb / $totalMb MB)" else ""

    fun updDownloaded(v: String) =
        if (isEn) "Version $v downloaded. Launching the installer..." else "Pobrano wersję $v. Uruchamiam instalator..."

    fun histDeleted(id: Long) = if (isEn) "Session #$id deleted." else "Usunięto sesję #$id."
    fun histDeleteFail(id: Long) =
        if (isEn) "Could not delete session #$id." else "Nie udało się usunąć sesji #$id."
    fun histLoadFail(id: Long) =
        if (isEn) "Could not load session #$id." else "Nie udało się wczytać sesji #$id."
    fun histImported(id: Long, n: Int) =
        if (isEn) "Imported session #$id ($n samples)." else "Zaimportowano sesję #$id ($n próbek)."
    fun histDeleteConfirm(id: Long, started: String, samples: Int) =
        if (isEn) "Session #$id ($started, samples: $samples) will be irreversibly deleted " +
            "from the phone storage, together with its text log."
        else "Sesja #$id ($started, próbki: $samples) zostanie nieodwracalnie usunięta " +
            "z pamięci telefonu, razem z logiem tekstowym."

    fun histSamples(n: Int) = if (isEn) "Samples: $n" else "Próbki: $n"
    fun histDtc(n: Int) = if (isEn) "DTC faults: $n" else "Błędy DTC: $n"

    fun stagedSizeErr(bytes: Int) =
        if (isEn) "Error: file size $bytes B (expected 512 kB / 524,288 B)"
        else "Błąd: rozmiar pliku $bytes B (oczekiwano 512 kB / 524 288 B)"

    fun stagedOk(kb: Int, stored: Int) =
        if (isEn) "File OK ($kb kB, checksum 0x%02X valid)".format(stored)
        else "Plik prawidłowy ($kb kB, suma 0x%02X zgodna)".format(stored)

    fun stagedBad(stored: Int, computed: Int) = csBad(stored, computed)

    fun stagedReadErr(msg: String?) =
        if (isEn) "File read error: ${msg?.take(80)}" else "Błąd odczytu pliku: ${msg?.take(80)}"

    fun shareDtcTitle(v: String, ts: String) =
        if (isEn) "Honda Diagnostic Tool v$v - DTC read" else "Honda Diagnostic Tool v$v - odczyt błędów DTC"
    fun shareDtcNone() =
        if (isEn) "DTC read: no stored faults ✓" else "Odczyt DTC: brak zapisanych błędów ✓"
    fun shareDtcCodes(n: Int) =
        if (isEn) "DTC read — fault codes ($n):" else "Odczyt DTC — kody błędów ($n):"
    fun shareGenerated(ts: String) =
        if (isEn) "Generated: $ts" else "Wygenerowano: $ts"

    fun romShareTitle(name: String) =
        if (isEn) "Motorcycle ROM backup ($name)" else "Kopia ROM motocykla ($name)"
    fun romShareText(name: String) =
        if (isEn) "ROM dump generated by the Honda Diagnostic Tool app ($name)"
        else "Zrzut ROM wygenerowany przez aplikację Honda Diagnostic Tool ($name)"

    // -- security wizard messages (emitted by core Flasher with [TAG] prefixes) --
    fun wizOffWait() =
        if (isEn) "[OFF] 🔑 STEP 1 of 3: TURN IGNITION OFF (key out) and wait..."
        else "[OFF] 🔑 KROK 1 z 3: TERAZ WYŁĄCZ ZAPŁON (kluczyk OFF) i czekaj..."

    fun wizOffShort() =
        if (isEn) "[OFF] 🔑 STEP 1 of 3: TURN IGNITION OFF (key out)"
        else "[OFF] 🔑 KROK 1 z 3: TERAZ WYŁĄCZ ZAPŁON (kluczyk OFF)"

    fun wizOffNudge() =
        if (isEn) "[OFF] Still waiting for the ignition OFF (key out)..."
        else "[OFF] Wciąż czekam na wyłączenie zapłonu (kluczyk OFF)..."

    fun wizOnDetected() =
        if (isEn) "[ON] ⚡ STEP 2 of 3: ECU detected after power-down — sending the security password!"
        else "[ON] ⚡ KROK 2 z 3: ECU wykryty po wyłączeniu — wysyłam hasło security!"

    fun wizOnTurn() =
        if (isEn) "[ON] ⚡ STEP 2 of 3: TURN IGNITION ON (key ON) — do not touch anything!"
        else "[ON] ⚡ KROK 2 z 3: TERAZ WŁĄCZ ZAPŁON (kluczyk ON) — nie klikaj niczego!"

    fun wizDone() =
        if (isEn) "[DONE] 🔓 STEP 3 of 3: UNLOCKED — password accepted"
        else "[DONE] 🔓 KROK 3 z 3: ODBLOKOWANO — hasło przyjęte"

    fun wizFailRejected() =
        if (isEn) "[FAIL] The ECU answered but rejected the password — try again (key OFF/ON)."
        else "[FAIL] ECU odpowiedziało, ale hasło odrzucone — spróbuj ponownie (kluczyk OFF/ON)."

    fun wizFailOnTimeout() =
        if (isEn) "[FAIL] The ignition-ON time limit (30 s) has been exceeded."
        else "[FAIL] Przekroczono limit czasu na włączenie zapłonu (30 s)."

    fun wizFailNoOff() =
        if (isEn) "[FAIL] Ignition OFF not detected (the ECU still answers). Please try again."
        else "[FAIL] Nie wykryto wyłączenia zapłonu (ECU nadal odpowiada). Spróbuj ponownie."

    fun secFailThrow() =
        if (isEn) "[FAIL] Failed to unlock Security Access — please try again (key OFF for 5 s, then ON)"
        else "[FAIL] Nie udało się odblokować Security Access — spróbuj ponownie (kluczyk OFF na 5 s, potem ON)"

    fun flashRecoverStart() =
        if (isEn) "Recovery mode (7B)..." else "Tryb awaryjny (7B)..."

    fun flashInitStart() =
        if (isEn) "Initializing write..." else "Inicjalizacja zapisu..."

    fun eraseConfirm() =
        if (isEn) "Erase: confirmation..." else "Kasowanie: potwierdzenie..."

    fun writeBlocksStart() =
        if (isEn) "Writing ROM blocks..." else "Zapisywanie bloków ROM..."

    fun flashFinish() =
        if (isEn) "Finalizing write..." else "Finalizacja zapisu..."

    fun flashDone() =
        if (isEn) "Finished successfully!" else "Zakończono pomyślnie!"

    fun writeBlockedErr(block: Int, total: Int) =
        if (isEn) "Block write error $block/$total: the ECU rejected the frame"
        else "Błąd zapisu bloku $block/$total: ECU odrzucił ramkę"

    fun badSizeErr(got: Int, want: Int) =
        if (isEn) "File size $got B differs from the required $want B"
        else "Rozmiar pliku $got B różni się od wymaganego $want B"

    fun csFileErr(stored: Int, computed: Int) =
        if (isEn) "Checksum error: stored 0x%02X, computed 0x%02X".format(stored, computed)
        else "Błąd sumy kontrolnej: zapisana 0x%02X, wyliczona 0x%02X".format(stored, computed)

    fun ecuShortErr(got: Int, want: Int) =
        if (isEn) "The ECU sent too few bytes: $got < $want"
        else "ECU przesłał za mało bajtów: $got < $want"

    fun warnBody(name: String) =
        if (isEn) "You are about to write the file \"$name\" to the motorcycle ECU memory.\n\n" +
            "1. Make sure the bike battery is healthy (min. 12.5 V).\n" +
            "2. Do NOT unplug the cable and do NOT turn the ignition off during the write.\n\n" +
            "Continue to the final confirmation?"
        else "Zamierzasz zapisać plik \"$name\" do pamięci ECU motocykla.\n\n" +
            "1. Upewnij się, że motocykl ma sprawny akumulator (min. 12.5V).\n" +
            "2. NIE rozłączaj kabla i NIE wyłączaj zapłonu w trakcie zapisu.\n\n" +
            "Czy chcesz przejść do ostatecznego potwierdzenia?"

    fun finalBody() =
        if (isEn) "The ECU will be erased and then programmed with the new content.\n" +
            "Click WRITE FLASH to start the process. Before the write, the app will run " +
            "the ROM mode entry procedure (key OFF → ON)."
        else "ECU zostanie skasowane, a następnie zaprogramowane nową zawartością.\n" +
            "Kliknij ZAPISZ FLASH, aby rozpocząć proces. Przed zapisem aplikacja " +
            "przeprowadzi procedurę wejścia w tryb ROM (kluczyk OFF → ON)."

    fun recoverBody(name: String) =
        if (isEn) "This function connects in the emergency mode (7B gateway) and flashes the selected file $name.\n" +
            "Use it only when the ECU does not respond normally after an interrupted write.\n\nStart?"
        else "Ta funkcja łączy się w trybie awaryjnym (brama 7B) i wgrywa wybrany plik $name.\n" +
            "Używaj tylko wtedy, gdy ECU nie odpowiada normalnie po przerwaniu zapisu.\n\nRozpocząć?"

    // -- link-layer exceptions (visible in error statuses) --
    fun linkNoEcho() = tr("brak echa z adaptera (kabel KKL bez echa lub odłączony)")
    fun linkNoHeader(timeoutMs: Int) =
        if (isEn) "no response header from the ECU (deadline ${timeoutMs}ms)"
        else "brak nagłówka odpowiedzi z ECU (deadline ${timeoutMs}ms)"
    fun linkBadLength(length: Int, headerHex: String) =
        if (isEn) "wrong response length $length (header $headerHex)"
        else "błędna długość odpowiedzi $length (nagłówek $headerHex)"
    fun linkTruncated(missing: Int) =
        if (isEn) "truncated ECU response ($missing B of the rest missing)"
        else "ucięta odpowiedź z ECU (oczekiwano $missing B reszty)"
    fun linkChecksum(frameHex: String) =
        if (isEn) "wrong checksum: $frameHex" else "błędna suma kontrolna: $frameHex"
    fun linkMaxRetries(attempts: Int, lastErr: String?) =
        if (isEn) "no response after $attempts attempts: ${lastErr ?: ""}"
        else "brak odpowiedzi po $attempts próbach: ${lastErr ?: ""}"
    fun usbNoConsent(name: String) =
        if (isEn) "No USB consent for $name (unplug and re-plug the OTG cable so Android asks again)"
        else "Brak zgody na USB dla $name (odłącz i podłącz kabel OTG, aby Android zapytał o zgodę)"

    // -- full session log --
    fun fullLogTitle(v: String) =
        if (isEn) "Honda Diagnostic Tool v$v - full session log"
        else "Honda Diagnostic Tool v$v - pełny log sesji"
    fun fullLogShareTitle(id: Long) =
        if (isEn) "Full session log #$id" else "Pełny log sesji #$id"
    fun fullLogShareText(id: Long) =
        if (isEn) "Honda Diagnostic Tool — full session log #$id"
        else "Honda Diagnostic Tool — pełny log sesji #$id"
    fun fullLogReadNone(ts: String) =
        if (isEn) "[$ts] READ: no stored faults" else "[$ts] ODCZYT: brak zapisanych błędów"
    fun fullLogReadCodes(ts: String, n: Int) =
        if (isEn) "[$ts] READ — fault codes ($n):" else "[$ts] ODCZYT - kody błędów ($n):"
    fun fullLogCleared(ts: String, codes: String) =
        if (isEn) "[$ts] CLEAR: fault memory erased (after clearing: $codes)"
        else "[$ts] KASOWANIE: pamięć błędów wykasowana (po kasowaniu: $codes)"
    fun fullLogSamples(n: Int) =
        if (isEn) "SAMPLES ($n):" else "PRÓBKI ($n):"
    fun samplesNone() = if (isEn) "-0 samples" else "−0 próbek"
    fun samplesWindow(n: Int, from: Int, to: Int, hi: Int) =
        if (isEn) "$n samples ($from–$to of $hi)" else "$n próbek ($from–$to z $hi)"

    // -- static strings (Polish -> English) ---------------------------------

    private val EN: Map<String, String> = mapOf(
        // menu / common
        "Połącz z ECU" to "Connect to ECU",
        "Rozłącz" to "Disconnect",
        "Symulator" to "Simulator",
        "Ustawienia…" to "Settings…",
        "Historia sesji…" to "Session history…",
        "Aktualizacje…" to "Updates…",
        "O programie…" to "About…",
        "Log komunikacji" to "Communication log",
        "Język / Language" to "Language / Język",
        "Anuluj" to "Cancel",
        "Zamknij" to "Close",
        "Importuj" to "Import",
        "OK" to "OK",
        "Status: " to "Status: ",
        "rozłączono" to "disconnected",
        "Autoconnect (połączenie po podłączeniu kabla)" to "Autoconnect (connect when the cable is plugged)",
        "Aplikacja sama łączy się z ECU po podłączeniu kabla i ponawia próbę, aż zapłon będzie włączony. Przerwa w zapłonie do 3 min nie kończy sesji; dłuższa zapisuje sesję i wznawia połączenie automatycznie." to "The app connects to the ECU on its own once the cable is plugged and retries until the ignition is on. An ignition-off stop of up to 3 min keeps the session; a longer one saves it and reconnects automatically.",
        "ECU nie odpowiada (zapłon OFF?)" to "ECU not responding (ignition off?)",
        "Automatyczne ponawianie połączenia z ECU..." to "Auto-retrying connection to ECU...",
        "ECU nie odpowiada (zapłon OFF lub kabel) — sesja zapisana" to "ECU not responding (ignition off or cable) — session saved",
        "zatrzymano odtwarzanie" to "replay stopped",
        "Anulowanie odczytu..." to "Cancelling read...",
        "Anulowanie zapisu..." to "Cancelling write...",
        "Anuluj procedurę" to "Cancel procedure",
        "Anulowanie..." to "Cancelling...",
        // USB receiver
        "Wykryto kabel USB — wybierz ⋮ → Połącz z ECU" to "USB cable detected — use ⋮ → Connect to ECU",
        "Odłączono kabel USB" to "USB cable disconnected",
        // DTC tab
        "Odczytaj DTC" to "Read DTC",
        "Udostępnij DTC" to "Share DTC",
        "Kasuj DTC..." to "Clear DTC...",
        "Brak kodów błędów — ECU nie zgłasza usterek." to "No fault codes — the ECU reports no issues.",
        "Kody błędów nie zostały jeszcze odczytane — kliknij „Odczytaj DTC”." to
            "Fault codes have not been read yet — click 'Read DTC'.",
        "Brak kodów błędów (ostatni odczyt)." to "No fault codes (last read).",
        "Brak połączenia — połącz z ECU, aby odczytać kody błędów." to
            "Not connected — connect to the ECU to read fault codes.",
        "Kasowanie DTC" to "Clear DTC",
        "Czy na pewno skasować wszystkie zapisane błędy z pamięci ECU?\n\n" +
            "Tej operacji NIE można cofnąć. Kody znikną z pamięci sterownika " +
            "(warto wcześniej zapisać raport przyciskiem „Udostępnij DTC”)."
            to "Really clear all stored fault codes from the ECU memory?\n\n" +
            "This operation CANNOT be undone. The codes will disappear from the " +
            "controller memory (save the report with 'Share DTC' first).",
        "Kasuj błędy" to "Clear faults",
        // updates
        "Dostępna aktualizacja" to "Update available",
        "Aktualizacje" to "Updates",
        "Sprawdź aktualizacje" to "Check for updates",
        "Sprawdzam..." to "Checking...",
        "Pobieram..." to "Downloading...",
        "Pomiń tę wersję" to "Skip this version",
        "Ta wersja została pominięta — przy starcie nie będzie już proponowana." to
            "This version was skipped — it will no longer be offered at startup.",
        "Źródło: http://88.156.223.110/android/ (weryfikacja SHA-256). " +
            "Android poprosi o zgodę na instalację nieznanej aplikacji."
            to "Source: http://88.156.223.110/android/ (SHA-256 verified). " +
            "Android will ask for permission to install unknown apps.",
        "Źródło: http://88.156.223.110/android/draft/ (kanał testowy, weryfikacja SHA-256). " +
            "Android poprosi o zgodę na instalację nieznanej aplikacji."
            to "Source: http://88.156.223.110/android/draft/ (test channel, SHA-256 verified). " +
            "Android will ask for permission to install unknown apps.",
        " (kanał testowy — draft)" to " (test channel — draft)",
        "Sprawdzam aktualizacje..." to "Checking for updates...",
        "Pobieranie anulowane." to "Download cancelled.",
        // about
        "O programie" to "About",
        "(skopiowano ✓)" to "(copied ✓)",
        "Podaj ten identyfikator przy wysyłce logu — dzięki niemu dane na serwerze " +
            "można dopasować do Twojej aplikacji."
            to "Give this identifier when sending a log — it lets the server data be " +
            "matched to your app installation.",
        "Diagnostyka Honda VFR800F (RC79) przez Honda K-Line (kabel KKL + USB-OTG)." to
            "Diagnostics for the Honda VFR800F (RC79) over Honda K-Line (KKL cable + USB-OTG).",
        "Autor: Sylwester Kajor (Polska)" to "Author: Sylwester Kajor (Poland)",
        "🌐 Strona pobierania (Android)" to "🌐 Download page (Android)",
        "Licencja: GNU GPL v3 lub nowsza (GPL-3.0-or-later)." to
            "License: GNU GPL v3 or later (GPL-3.0-or-later).",
        // history dialog
        "Historia sesji" to "Session history",
        "Brak zapisanych sesji.\nSesje zapisują się automatycznie po połączeniu z motocyklem lub symulatorem." to
            "No saved sessions.\nSessions are saved automatically after connecting to the motorcycle.",
        "Sesja" to "Session",
        "w toku" to "(ongoing)",
        "▶ Odtwórz" to "▶ Replay",
        "Udostępnij" to "Share",
        "Log sesji" to "Session log",
        "Usunąć sesję?" to "Delete session?",
        "Usuń" to "Delete",
        // settings
        "Ustawienia" to "Settings",
        "Zapisuj sesje (.hvfr)" to "Save sessions (.hvfr)",
        "Automatycznie zapisuje próbki i DTC do historii z możliwością odtworzenia i udostępnienia." to
            "Automatically saves samples and DTC events to the history, with replay and sharing.",
        "Zapisuj pełny log tekstowy" to "Save full text log",
        "Tworzy czytelny plik .txt z każdą próbką i zdarzeniem DTC gotowy do wysłania." to
            "Creates a readable .txt file with every sample and DTC event, ready to send.",
        "Echo adaptera KKL (odbicie TX)" to "KKL adapter echo (TX echo)",
        "Domyślnie włączone (aplikacja najpierw odrzuca echo nadanej ramki, jak w kablach VAG KKL). Wyłącz, jeśli używasz adaptera z separacją linii." to
            "Enabled by default (the app discards the echo of sent frames first, like VAG KKL cables). " +
            "Turn it off if you use an adapter with line isolation.",
        // app log dialog
        "Log diagnostyczny" to "Diagnostic log",
        "Wyślij na serwer" to "Send to server",
        "Kopiuj" to "Copy",
        "Skopiowano do schowka" to "Copied to clipboard",
        "Wyczyść log" to "Clear log",
        "Wyczyść log sesji" to "Clear session log",
        "Wysłano na serwer pomyślnie ✓" to "Sent to the server successfully ✓",
        // session-scoped communication log
        "cała aplikacja — brak sesji" to "whole app — no session",
        "sesja z historii #" to "session from history #",
        "bieżąca sesja #" to "current session #",
        "wybrana sesja #" to "selected session #",
        "ostatnia sesja #" to "last session #",
        "(brak wpisu logu komunikacji dla tej sesji)" to
            "(no communication log entries for this session)",
        "Log komunikacji — sesja #" to "Communication log — session #",
        // combined session log (data + communication frames)
        "LOG KOMUNIKACJI (ramki TX/RX):" to "COMMUNICATION LOG (TX/RX frames):",
        "Plik .hvfr" to ".hvfr file",
        // ECU model selection
        "Model ECU…" to "ECU model…",
        "Model ECU" to "ECU model",
        "Auto — rozpoznawanie automatyczne (zalecane)" to
            "Auto — automatic detection (recommended)",
        "Zmiana zadziała przy następnym połączeniu." to
            "The change takes effect on the next connection.",
        "Wykryto przy ostatnim połączeniu: " to "Detected on the last connection: ",
        "Identyfikator kalibracji: " to "Calibration ID: ",
        "Nieznany ECU" to "Unknown ECU",
        "Rozpoznano sterownik" to "ECU identified",
        "Tabela live: " to "Live table: ",
        "Tryb diagnostyczny (Skaner tabel)" to "Diagnostic mode (table scanner)",
        // Bluetooth K-Line bridge (ESP32 + L9637D)
        "Po\u0142\u0105cz przez Bluetooth" to "Connect via Bluetooth",
        "\u0142\u010cz\u0119 przez Bluetooth..." to "connecting Bluetooth...",
        "Bluetooth połączony — szukam ECU..." to
            "Bluetooth connected — searching for ECU...",
        "Po\u0142\u0105cz przez Wi-Fi" to "Connect via Wi-Fi",
        "\u0142\u010cz\u0119 przez Wi-Fi..." to "connecting Wi-Fi...",
        "Wi-Fi po\u0142\u0105czony — szukam ECU..." to
            "Wi-Fi connected — searching for ECU...",
        "Wybierz sieć mostka w ustawieniach Wi-Fi..." to
            "Select the bridge network in Wi-Fi settings...",
        "Wybierz urz\u0105dzenie Bluetooth" to "Select Bluetooth device",
        "Zmie\u0144 urz\u0105dzenie Bluetooth\u2026" to "Change Bluetooth device\u2026",
        "Brak sparowanych urz\u0105dze\u0144 Bluetooth." to "No paired Bluetooth devices.",
        "(bez nazwy)" to "(no name)",
        "Mostek: ESP32 + L9637D (SPP, 10400 bps)" to "Bridge: ESP32 + L9637D (SPP, 10400 bps)",
        "Bluetooth niedost\u0119pny" to "Bluetooth unavailable",
        "Brak uprawnienia Bluetooth" to "Bluetooth permission missing",
        // session history: rename / delete lock
        "Nazwa sesji" to "Session name",
        "Nazwa w\u0142asna" to "Custom name",
        "Zapisz" to "Save",
        "Zablokuj przed usuni\u0119ciem" to "Lock against deletion",
        "Sesja zablokowana przed usuni\u0119ciem." to "Session locked against deletion.",
        "Nazwa sesji zmieniona." to "Session renamed.",
        "Nie uda\u0142o si\u0119 zmieni\u0107 nazwy sesji." to "Failed to rename the session.",
        // ROM flash-write blocked on unverified ECU profiles
        "Wgrywanie ROM — funkcja w przygotowaniu" to
            "ROM flash — function in preparation",
        "Wgrywanie ROM nie jest jeszcze zweryfikowane dla tego modelu ECU " +
            "i może go trwale uszkodzić. Funkcja jest zablokowana. " +
            "Aktualnie wspierane jest tylko VFR800F (RC79)." to
            "ROM flashing is not yet verified for this ECU model and may " +
            "permanently damage it. Flashing is blocked. Only the VFR800F " +
            "(RC79) is currently supported.",
        // cockpit clock tile (bottom row, cycles on tap)
        "GODZINA" to "TIME",
        "DATA" to "DATE",
        "CZAS PRZEJAZDU" to "RIDE TIME",
        // ROM / Flash tab
        "Kopia ROM, zapis Flash i Recovery" to "ROM backup, flash write and recovery",
        "Akumulator" to "Battery",
        "Kopia zapasowa ROM (odczyt z ECU)" to "ROM backup (read from ECU)",
        "Zrzut pamięci Flash do pliku .bin (zapis w Pobranych)." to
            "Flash memory dump to a .bin file (saved in Downloads).",
        "Rozmiar:" to "Size:",
        "Zgraj ROM" to "Read ROM",
        "Przerwij" to "Abort",
        "Udostępnij .bin" to "Share .bin",
        "Wgrywanie pamięci Flash (zapis ROM)" to "Flash memory write (ROM write)",
        "Plik .bin z poprawną sumą kontrolną; akumulator > 12.5 V." to
            "A .bin file with a valid checksum; battery > 12.5 V.",
        "Wybierz plik .bin..." to "Choose a .bin file...",
        "Zmień plik" to "Change file",
        "Wgraj Flash" to "Flash ROM",
        "Wybrany plik jest niedostępny — wybierz plik ponownie." to
            "The selected file is unavailable — choose the file again.",
        "Nie sprawdzono sumy kontrolnej" to "Checksum not verified",
        "Ostrzeżenie przed zapisem Flash" to "Flash write warning",
        "Rozumiem, dalej" to "I understand, continue",
        "Ostateczne potwierdzenie" to "Final confirmation",
        "ZAPISZ FLASH" to "WRITE FLASH",
        "Ratunkowe wgrywanie (Recovery 7B)" to "Emergency flashing (Recovery 7B)",
        "Uruchom Recovery" to "Start recovery",
        "Tryb awaryjny (Recovery 7B)" to "Emergency mode (Recovery 7B)",
        "Odzyskiwanie ECU po nieudanym zapisie." to "ECU recovery after a failed write.",
        "• plik w" to "• file at",
        " • Nie udało się zapisać w Pobranych:" to " • Failed to copy to Downloads:",
        " • Nie udało się zapisać kopii w Pobranych:" to " • Failed to copy to Downloads:",
        " • błąd zapisu w Pobranych:" to " • Downloads save error:",
        " • Nie udało się zapisać kopii w Pobranych" to " • Failed to copy to Downloads",
        // ROM read result dialog
        "Odczyt ROM — wszystko OK ✓" to "ROM read — all OK ✓",
        "Odczyt ROM — problem z sumą kontrolną" to "ROM read — checksum problem",
        "Odczyt ROM — problem z zapisem kopii" to "ROM read — copy save problem",
        "Odczyt ROM — BŁĄD" to "ROM read — ERROR",
        "Odczyt ROM przerwany" to "ROM read aborted",
        "Błąd procedury odczytu ROM." to "ROM read procedure error.",
        // procedure wizard (dialog)
        "Procedura wejścia w tryb ROM" to "ROM mode entry procedure",
        "Błąd procedury security" to "Security procedure error",
        "PROCEDURA PRZERWANA" to "PROCEDURE ABORTED",
        "TERAZ WYŁĄCZ ZAPŁON" to "TURN IGNITION OFF NOW",
        "TERAZ WŁĄCZ ZAPŁON" to "TURN IGNITION ON NOW",
        "ODBLOKOWANO — start operacji" to "UNLOCKED — starting operation",
        "kluczyk w pozycji OFF" to "key in the OFF position",
        "przekręć kluczyk na ON — nie klikaj niczego" to "turn the key to ON — do not touch anything",
        "hasło przyjęte przez ECU" to "password accepted by the ECU",
        "Aplikacja sama wykryje uśpienie ECU (do 25 s)\ni natychmiast poprosi o włączenie zapłonu." to
            "The app will detect the ECU going to sleep (up to 25 s)\nand immediately ask for the ignition ON.",
        "Hasło security zostanie wysłane automatycznie\nw oknie rozruchu ECU (do 30 s)." to
            "The security password will be sent automatically\nduring the ECU boot window (up to 30 s).",
        "Hasło przyjęte — rozpoczynam operację na pamięci ROM." to
            "Password accepted — starting the ROM memory operation.",
        "Po chwili procedura zostanie powtórzona automatycznie." to
            "The procedure will be repeated automatically in a moment.",
        "Trwa komunikacja z ECU. Nie odłączaj kabla." to
            "Communicating with the ECU. Do not unplug the cable.",
        "Ekran pozostanie włączony do końca procedury.\nNie zamykaj aplikacji i nie odłączaj kabla USB." to
            "The screen stays on until the procedure ends.\nDo not close the app and do not unplug the USB cable.",
        "Czas kroku: " to "Step time: ",
        // chart
        "PAUZA" to "PAUSE",
        "ODTWARZANIE" to "REPLAY",
        "ODTW. PAUZA" to "REPLAY PAUSE",
        "Prędkość" to "Speed",
        "Wtrysk" to "Injector",
        "Zapłon" to "Ignition",
        "Paliwo" to "Fuel",
        "Próbki" to "Samples",
        "Lewa:" to "Left:",
        "Prawa:" to "Right:",
        "RPM — obroty silnika" to "RPM — engine speed",
        "Spalanie" to "Fuel",
        "Spalanie - L/100 km" to "Fuel - L/100 km",
        // flash write / misc fragments
        "Rozpoczynam Recovery (7B)..." to "Starting recovery (7B)...",
        "Rozpoczynam zapis..." to "Starting write...",
        " (Suma kontrolna skorygowana)" to " (checksum corrected)",
        "Zapis anulowany przez użytkownika." to "Write cancelled by the user.",
        "BŁĄD zapisu: " to "WRITE ERROR: ",
        "Błąd udostępniania pliku: " to "File sharing error: ",
        "Nie udało się utworzyć pełnego logu." to "Could not create the full log.",
        "Nie udało się udostępnić logu: " to "Could not share the log: ",
        "Brak pliku sesji #" to "Session file missing #",
        "Błąd udostępniania: " to "Sharing error: ",
        "Nie udało się udostępnić DTC: " to "Could not share DTC: ",
        "Nie udało się zaimportować sesji: " to "Could not import session: ",
        "Nie udało się otworzyć wyboru pliku: " to "Could not open the file picker: ",
        "Wybierz port: " to "Select port: ",
        "BŁĄD odczytu: " to "READ ERROR: ",
        "nieznany błąd" to "unknown error",
        "• błąd zapisu w Pobranych:" to "• Downloads save error:",
        "Błąd sprawdzania: " to "Check error: ",
        "Nie udało się otworzyć ustawień: " to "Could not open the settings: ",
        "Błąd instalatora: " to "Installer error: ",
        "Błąd pobierania: " to "Download error: ",
        "Zezwól na instalację z tej aplikacji, wróć i kliknij \"Zainstaluj\" ponownie." to
            "Allow installing apps from this source, come back and click \"Install\" again.",
        "Zainstaluj " to "Install ",
        "Pobierz " to "Download ",
        "ID instalacji: " to "Installation ID: ",
        "Wybrany: " to "Selected: ",
        "Log komunikacji aplikacji" to "App communication log",
        "Log komunikacji (USB / K-Line) Honda Diagnostic Tool" to
            "Communication log (USB / K-Line) of Honda Diagnostic Tool",
        "nieznany kod" to "unknown code",
        // audit round 1 — missing tr() keys
        "BŁĄD kasowania DTC: " to "DTC clear ERROR: ",
        "Błąd serwera HTTP " to "Server HTTP error ",
        "Błąd wysyłania: " to "Send error: ",
        "Błąd zapisu sesji: " to "Session save error: ",
        "DTC skasowane; odczyt po kasowaniu: " to "DTC cleared; post-clear read: ",
        "Nie znaleziono adaptera FTDI — podłącz kabel USB-OTG i spróbuj ponownie" to
            "FTDI adapter not found — connect the USB-OTG cable and try again",
        "Odczyt DTC" to "DTC read",
        "Odmowa dostępu do USB — nie można połączyć z kablem" to
            "USB access denied — cannot connect to the cable",
        "Prośba o zgodę na dostęp do kabla USB..." to "Asking for the USB cable access permission...",
        "Przyznano dostęp do USB — łączę z ECU..." to "USB access granted — connecting to the ECU...",
        "Rozłącz się przed odtworzeniem sesji." to "Disconnect before replaying a session.",
        "Za mało próbek do odtworzenia (" to "Too few samples to replay (",
        // audit round 1 — newly wrapped strings
        "Nawiązuję połączenie z ECU..." to "Connecting to the ECU...",
        "Wysyłam log na serwer..." to "Sending the log to the server...",
        "Druga wartość:" to "Second value:",
        "▶ Wznów" to "▶ Resume",
        "⏸ Pauza" to "⏸ Pause",
        "ECT — temperatura cieczy" to "ECT — coolant temp",
        "IAT — temperatura dolotu" to "IAT — intake temp",
        "TPS — przepustnica" to "TPS — throttle",
        "MAP — ciśnienie" to "MAP — pressure",
        "brak urządzenia USB" to "no USB device",
        "ECU nie odpowiedział (czy zapłon jest ON?)" to "The ECU did not answer (is the ignition ON?)",
        "(brak wpisów w logu)" to "(no log entries)",
        "brak" to "none",
        "Nie udało się utworzyć pliku w Pobranych" to "Could not create the file in Downloads",
        "Nie udało się otworzyć pliku w Pobranych" to "Could not open the file in Downloads",
        "Brak dostępu do folderu Pobrane" to "No access to the Downloads folder",
        "brak echa z adaptera (kabel KKL bez echa lub odłączony)" to
            "no echo from the adapter (echo-less KKL cable or disconnected)",
        "nagłówek " to "header ",
        // FullLog labels
        "Sesja: #" to "Session: #",
        "Etykieta:" to "Label:",
        "Rozpoczęto:" to "Started:",
        "Zakończono:" to "Ended:",
        "(trwa)" to "(ongoing)",
        "Zdarzenia DTC:" to "DTC events:",
        "ZDARZENIA DTC:" to "DTC EVENTS:",
        "(brak)" to "(none)",
        "ODCZYT: brak zapisanych błędów" to "READ: no stored faults",
        // audit round 1 — chart status fragments
        "odtwarzanie" to "replaying",
        "zatrzymane" to "stopped",
        "teraz" to "now",
        // session history: ride summary
        "Podsumowanie" to "Summary",
        "Podsumowanie sesji" to "Session summary",
        "Podsumowanie jazdy" to "Ride summary",
        "Opóźnienie maksymalne" to "Maximum deceleration",
        "SPAL." to "FUEL",
        "ŚR." to "AVG.",
        "MAKS." to "MAX.",
        "RAZEM" to "TOTAL",
        "Brak próbek w tej sesji." to "No samples in this session.",
        "Prędkość średnia" to "Average speed",
        "Prędkość maksymalna" to "Maximum speed",
        "Średnie spalanie" to "Average fuel",
        "Spalanie maksymalne" to "Maximum fuel",
        "TPS średnie" to "Average TPS",
        "TPS maksymalne" to "Maximum TPS",
        "Przejechany dystans" to "Distance travelled",
        "Czas przejazdu" to "Ride time",
        "Przyspieszenie maksymalne" to "Maximum acceleration",
        "RPM średnie" to "Average RPM",
        "RPM maksymalne" to "Maximum RPM",
        "obr/min" to "rpm",
        "Przyspieszenie" to "Acceleration",
        "Kliknij nazwę wartości, aby zobaczyć wykres (krzywa w czasie i rozkład)." to
            "Tap a value name to show its chart (time curve and distribution).",
        "Tryb ciemny" to "Dark mode",
        "Ciemny motyw całej aplikacji (okna, przyciski, tła). Działa od razu i jest zapamiętywany." to
            "Dark theme for the whole app (dialogs, buttons, backgrounds). Applies instantly and is remembered.",
        "Wartości na żywo" to "Live values",
        "Wybierz, które wartości pokazywać w trybie live (maksymalnie 8). Licznik Próbki jest zawsze widoczny." to
            "Choose which values to show in live mode (up to 8). The Samples counter is always visible.",
        "Paski" to "Bars",
        // Kokpit tab
        "Kokpit" to "Cockpit",
        "Wybierz kokpit" to "Pick a dashboard",
        "Pełnoekranowe wskaźniki; wybór zostaje zapamiętany (powrót do wyboru — przycisk Wstecz)." to
            "Full-screen gauges; the choice is remembered (return to the picker with Back).",
        "Zmień" to "Change",
        "Połącz z ECU, aby zobaczyć wskaźniki." to "Connect to the ECU to see the gauges.",
        "Sport" to "Sport",
        "Dwa wielkie łuki: obrotomierz i prędkościomierz." to "Two big arcs: tachometer and speedometer.",
        "Cyfrowy" to "Digital",
        "Pasek RPM z gradientem, wielki prędkościomierz, bieg z ECU, dystans i średnie." to
            "Gradient RPM bar, huge speedometer, ECU gear, distance and averages.",
        "DYSTANS" to "DISTANCE",
        "ŚREDNIA PRĘDKOŚĆ" to "AVG. SPEED",
        "TEMP." to "TEMP.",
        "TEMP. ECT" to "TEMP. ECT",
        "Zerowanie dystansu" to "Reset distance",
        "Zerowanie średniej prędkości" to "Reset average speed",
        "Zerowanie średniego spalania" to "Reset average fuel",
        "Wyzerować od tego momentu i liczyć od nowa?" to
            "Zero this counter from this moment and count it again?",
        "Wyzeruj" to "Zero",
        "BIEG" to "GEAR",
        "ŚREDNIE SPALANIE" to "AVG. FUEL",
        "Duże paski RPM, prędkości, TPS i MAP." to "Big bars for RPM, speed, TPS and MAP.",
        "Kompakt" to "Compact",
        "Łuk RPM + wielka prędkość + paski ECT i paliwa." to "RPM arc + big speed + ECT and fuel bars.",
        "Tachometr" to "Tachometer",
        "Segmentowy łuk 0-12 ×1000 obr/min z czerwoną strefą, wielka prędkość, zegar i średnie spalanie." to
            "Segmented 0-12 ×1000 rpm arc with red zone, huge speed, clock and average fuel use.",
        "Średnie spalanie" to "Avg. fuel",
        "zegar" to "clock",
        "Bieg" to "Gear",
        // Table scanner tab
        "Skaner tabel" to "Table scanner",
        "Skaner tabel…" to "Table scanner…",
        "Skanuj 0x00-0xFF" to "Scan 0x00-0xFF",
        "Skanuję tabele 0x00-0xFF..." to "Scanning tables 0x00-0xFF...",
        "Skanowanie zakończone" to "Scan finished",
        "Skan przerwany (rozłączono)." to "Scan aborted (disconnected).",
        "Odpowiada: " to "Responding: ",
        "puste = tabela nie istnieje w ECU" to "empty = the table does not exist in the ECU",
        "Połącz z ECU, aby skanować tabele." to "Connect to the ECU to scan tables.",
        "Tryb diagnostyczny: ECU nie ma znanej tabeli live — skan 0x00-0xFF nadal działa." to
            "Diagnostic mode: the ECU has no known live table — the 0x00-0xFF scan still works.",
        "Udostępnij JSON" to "Share JSON",
        "Udostępnij TXT" to "Share TXT",
        "Wyślij na serwer" to "Send to server",
        "Etykieta skanu (np. N, 1, paliwo pełny)" to "Scan label (e.g. N, 1, fuel full)",
        "Wysyłam raport na serwer..." to "Uploading report to server...",
        "mediana" to "median",
        "średnia" to "mean",
        "Log" to "Log",
    )
}
