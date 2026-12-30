# Honda Diagnostic Tool — Android (MVP)

Wersja mobilna diagnostyki Hondy K-Line na **kabel KKL (FTDI FT232RL) + adapter USB-OTG**.

## Stack
- Kotlin + Jetpack Compose (Material 3)
- `usb-serial-for-android` (FTDI driver, USB-OTG) — 10400 bps, break 70/130 ms (Honda wake)
- Protokół przeniesiony 1:1 z `../src/honda_vfr800f_diagnostic/core` (frames/link/decode/honda)

## Zakres MVP
- **Tryb poziomy:** wszystko na jednym ekranie — status połączenia i wybór drugiej wartości w górnym pasku tytułowym; parametry live w kolumnie po lewej rozłożone równomiernie na całą wysokość (większa czcionka 12/14 sp), wykres po prawej; kompaktowe paski (górny 42 dp, dolna listwa zakładek 30 dp)
- Połączenie (**menu ⋮** w górnym pasku):
  1. **Połącz z ECU** (automatycznie wykrywa podłączony kabel FTDI i łączy) / Rozłącz
  2. **Symulator** (wbudowany symulator — działa bez kabla i bez ECU; od 0.9.91 odtwarza
     zarejestrowaną sesję z realnej jazdy: 6371 próbek / 15 min, oryginalne tempo, zapętlone)
  3. **Ustawienia…** (przełączniki trwałego zapisu sesji .hvfr i pełnego logu tekstowego)
  4. **Aktualizacje…** (wersja, SHA-256, pobieranie/instalacja)
  oraz narzędzia: Historia sesji, Pełny log sesji, Zapisz sesję teraz, lista portów USB
- Wykres: przycisk **⏸ Pauza / ▶ Wznów** (kolor ciemny grafit) + **poziomy suwak przewijania** przez całą historię (obszar dotyku 40 dp, uchwyt 26 dp; tap lub przeciągnięcie, ruch suwakiem sam włącza pauzę; próbki dalej się rejestrują, wykres i parametry stoją na oglądanym momencie); bufor 3600 próbek (~9 min), okno 150 próbek (~22 s); etykieta drugiej wartości wyrównana do prawej krawędzi; wybór wartości obu osi **zapamiętywany** między uruchomieniami (od 0.9.96)
- DTC (zakładka): odczyt (z tabeli ECM ID, przez aktywną sesję), opisy kodów na liście oraz **Udostępnij DTC** (raport tekstowy z kodami, hex i opisami)
- **Sesje i historia**: każda sesja live jest na stałe nagrywana (próbki, metadane, zdarzenia DTC) do pliku `.hvfr` w `filesDir/sessions/` oraz czytelnego logu w `filesDir/logs/` (oba domyślnie włączone, konfigurowalne w Ustawieniach); zapis przy rozłączeniu, cykliczny checkpoint i ręcznie **menu ⋮ → „Zapisz sesję teraz”**
- **Historia sesji** (menu ⋮ → „Historia sesji…"): lista zapisanych sesji, przyciski **Odtwórz** (replay na wykresie i parametrach: Pauza/Wznów, Stop, suwak przez całą sesję), **Udostępnij** (plik `.hvfr` przez FileProvider; w 0.9.160–0.9.167 przycisk udostępniał połączony log TXT — przywrócone w 0.9.168 po zgłoszeniu, TXT udostępnia się z podglądu „Log sesji") i **Log sesji** (od 0.9.160: jeden podgląd z WSZYSTKIM — metadane, DTC, próbki i surowe ramki TX/RX tej sesji — z przyciskami „Wyślij na serwer", „Udostępnij" (TXT) i „Plik .hvfr"); **Importuj** (od 0.9.96, przycisk na górnym pasku okna Historii): wybór pliku `.hvfr` udostępnionego z Windows lub innego telefonu — sesja trafia do historii (ponowny import nie nadpisuje istniejącej); przełączenie zakładki nie przerywa odtwarzania (od 0.9.97)
- **Aktualizacja** (od 0.9.36, świadoma kanału od 0.9.127): sprawdzanie manifestu przy starcie + **menu ⋮ → „Aktualizacje…”** (okno z wersją, statusem, przyciskami Sprawdź/Pobierz/Zainstaluj) → APK z SHA-256 → systemowy instalator. Buildy robocze (`draft`, domyślne) sprawdzają `android/draft/manifest.json`, a potem oficjalny; buildy oficjalne (`-PupdateChannel=official`) tylko oficjalny.
- Testy JVM: 195/195 (5 `ConnectionPolicyTest` + 6 `ReplayTest` + 5 `FlasherTest` + 3 `FuelDisplayTest` + 9 `FramesTest` + 5 `LinkTest` + 4 `LiveCellsTest` + 4 `GaugeMathTest` + 4 `GaugeColorsTest` + 5 `TempBarTest` + 6 `DigitCellsTest` + 8 `TripCountersTest` + 4 `AverageSpeedGateTest` + 3 `ReadoutGateTest` + 3 `CockpitStyleTest` + 3 `DigitalRpmTest` + 4 `TableScanTest` + 7 `ChartAxisTest` + 5 `ChartCurveTest` + 7 `RideSummaryTest` + 9 `SessionTest` + 3 `SessionLogTest` + 3 `TpsClampTest` + 13 `UpdaterTest` + 3 `GearPosTest` + 8 `TripStatsTest` + 9 `SpeedSmootherTest` + 6 `UnknownEcuTest` + 10 `GearFilterTest` + 13 `SessionRawTest` + 5 `EcuProfilesTest` + 3 `DctGearTest` + 4 `CockpitClockTest` + 2 `SampleSessionTest` + 1 `SessionTest.rename`)

## Aktualizacje
- Manifesty: oficjalny `http://88.156.223.110/android/manifest.json`
  i roboczy `http://88.156.223.110/android/draft/manifest.json`
  (katalog na serwerze: `/var/www/BACKUP/HondaDiagnosticTool`, nginx `location /android/`)
- **Kanał w APK** (0.9.127): kanał aktualizacji jest wbudowany w build
  (`BuildConfig.UPDATE_CHANNEL`, znacznik `HVFR-UPDATE-CHANNEL:draft|official`
  w dex). Build roboczy (domyślny, `gradle ... assembleDebug`) sprawdza
  najpierw `draft/manifest.json`, a gdy tam nic nowszego — oficjalny
  (dzięki temu tester przejdzie na oficjalne wydanie, gdy będzie nowsze).
  Build oficjalny (`gradle ... -PupdateChannel=official assembleDebug`)
  sprawdza wyłącznie oficjalny manifest i nigdy nie zainstaluje wersji
  roboczej. `publish_android.py` odrzuca APK, którego kanał nie zgadza się
  z `--channel`.
- **Kanały publikacji** (`tools/publish_android.py --channel draft|official`):
  - `draft` (domyślny) → `/var/www/BACKUP/HondaDiagnosticTool/draft/`
    = `http://88.156.223.110/android/draft/` — **wersje robocze/testowe**;
    nie rusza oficjalnego linku, manifestu ani strony `/android/`.
  - `official` → `/var/www/BACKUP/HondaDiagnosticTool/` = `http://88.156.223.110/android/`
    — **tylko na wyraźną zgodę użytkownika** („publikuj”); archiwizuje
    poprzednią wersję oficjalną w `versions/`.
- Publikacja robocza po zbudowaniu APK (z `C:\HVFR`):
  `.venv\Scripts\python.exe tools\publish_android.py --apk C:\HVFR-android\app\build\outputs\apk\debug\app-debug.apk`
  (link testowy: `http://88.156.223.110/android/draft/`); wydanie oficjalne:
  `... publish_android.py --channel official --apk ...` (APK zbudowany
  z `-PupdateChannel=official`)
  (upload po kluczu `~/.ssh/hvfr_update_ed25519`)
- Pierwsza instalacja po zmianie: pobierz APK przez licznik (`http://88.156.223.110/android/dl.php?f=apk`);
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
- [x] Odczyt ROM (backup) — security access, wybór rozmiaru, weryfikacja sumy kontrolnej (od 0.9.49)
- [x] Replay sesji (zapis `.hvfr`, historia, odtwarzanie, udostępnianie; od 0.9.43)
- [x] Flash write (weryfikacja pliku i sumy kontrolnej, potwierdzenia, recovery 7B; od 0.9.49)
- Odczyt ROM (0.9.71): ramka żądania flash 1:1 jak Windows — 4 bajty danych (`addr>>16, addr&0xFF, (addr>>8)&0xFF, chunk`, length 0x09); wersje ≤0.9.70 wysyłały zbędne 5. zero i ECU po cichu ignorował odczyt. Bez restartu procedury po błędzie.
- Log diagnostyczny (0.9.72): „Wyślij log" wysyła ostatnie 1 MB `app_debug.log` z dysku; masowy odczyt flash nie spamuje ramkami (`logFrames = false`), są wpisy `[ROM]` o postępie i sumie kontrolnej.
- Zapis ROM (0.9.73/0.9.74): zrzut `.bin` (także przerwany) jest kopiowany do publicznego folderu `Download` (Android 10+ przez MediaStore, bez uprawnień).
- Podpisywanie (0.9.74): wszystkie wydania muszą być podpisane kluczem `C:\Users\BOLEK\.android\debug.keystore` (cert SHA-256 `949d8fc0a85f456873bd2648682924b46631d56deb048563fd4d3249b46228bb`); `tools/publish_android.py` weryfikuje to przez `apksigner` i przerywa publikację przy niezgodności (inny klucz = „pakiet powoduje konflikt z istniejącym pakietem” przy aktualizacji).
- UI/UX (0.9.75): okno wyniku odczytu ROM z wymaganym kliknięciem OK; nowa ikona Honda (adaptive + PNG); `launchMode=singleTop` i odbiornik USB (brak „przeładowania” po podłączeniu kabla); DTC bez „(albo brak połączenia)” (komunikat wg statusu); górny pasek zielony/pomarańczowy/czerwony (USB/symulator/rozłączono); „Zgraj ROM” → „Przerwij” po prawej + gruby niebieski pasek postępu w miejscu przycisku; ekran ROM/Flash mieści się na jednym ekranie w pionie i poziomie; napięcie akumulatora dużą czcionką u góry po prawej na ekranie zgrywania/wgrywania i w kreatorze.
- Autoaktualizacja przy starcie (0.9.76): przy uruchomieniu aplikacja sprawdza manifest
  i przy nowszej wersji sama otwiera okno aktualizacji; „Pomiń tę wersję” zapamiętuje
  versionCode (pominięta wersja nie będzie proponowana przy startach; nowsze znowu tak,
  a pominiętą można zainstalować ręcznie z menu ⋮ → Aktualizacje…).
- Anulowanie procedury security (0.9.76): kreator ma przycisk „Anuluj procedurę” na każdym
  etapie (kluczyk OFF, kluczyk ON, wysyłanie hasła, odczyt); natychmiast przerywa
  oczekiwanie, security i odczyt flash, a okno wyniku pokazuje „Odczyt ROM przerwany”.
- Wgrywanie ROM (0.9.77): wybór pliku otwiera folder Download (EXTRA_INITIAL_URI) i nie
  przełącza już zakładki (stan zakładki i wyboru pliku zapisywany; plik kopiowany do cache);
  „Wgraj Flash” prowadzi przez tę samą procedurę security co odczyt (kreator z Anuluj,
  bezpiecznie: tylko do startu kasowania); dialogi ostrzeżeń mieszczą się w poziomie
  (kompakt + przewijanie); menu ⋮ → „O programie…” (wersja, autor, kontakt, licencja).
- Historia sesji (0.9.78): przycisk kosza przy każdej sesji (z potwierdzeniem; usuwa .hvfr
  i towarzyszący log tekstowy); „Odtwórz” pokazuje kody DTC z ostatniego odczytu sesji
  w zakładce DTC i startuje odtwarzanie automatycznie; nowe połączenie czyści stan DTC.
- Ustawienia (0.9.79): okno w trybie poziomym mieści teksty — przewijana treść, kompaktowa
  czcionka w poziomie, okno 94% szerokości ekranu.
- Obrót ekranu (0.9.80): każda zakładka ma jedno wywołanie (orientacja jako parametr) — obrót
  nie gubi już stanu ROM/Flash (wybór pliku, otwarte dialogi, komunikaty); przewijanie przeniesione
  do środka zakładek.
- Menu i historia (0.9.81): sesje symulatora nie trafiają do Historii sesji; „Historia sesji…”
  przed „Aktualizacje…” w menu; usunięte pozycje „Log sesji” (pełny log jest w Historii)
  i „Odśwież listę USB” (automatyczne odświeżanie).
- Nowe logo (0.9.82): ikona aplikacji = emblemat skrzydła Honda (legacy PNG + adaptive icon
  z radialnym gradientem); logo także w menu ⋮ → „O programie…”.
- ID instalacji (0.9.83): losowy UUID widoczny w „O programie…” (klik = kopiuj) i w nagłówku
  każdego wysyłanego logu (APP-ID) — jednoznaczna identyfikacja danych na serwerze.
- Język (0.9.84): przełącznik Polski/English w menu (zmiana na żywo, zapamiętywana);
  tłumaczenie EN zgodne ze słownikiem aplikacji PC (i18n.py); L10n w pl/hvfr/hondadtool
  (polskie źródła jako klucze + mapowanie EN + helpery dla komunikatów parametryzowanych).
  Ikona (0.9.85): emblemat zmniejszony do strefy bezpiecznej 66 dp (całe okrągłe logo
  Telemetria (0.9.87): User-Agent z wersją (HondaDiagnosticTool-Android/X.Y.Z) —
  serwer zapisuje pobrania/sprawdzenia do bazy honda_downloads (IP, data, wersja, geo).
  Zakladki (0.9.88): zaznaczona zakladka na dolnej listwie = niebieskie tlo z bialym tekstem
  (poprzednio slabo widoczne secondaryContainer).
  Tryb live (0.9.90): ekran nie wygasa i nie blokuje sie podczas polaczenia z ECU
  (FLAG_KEEP_SCREEN_ON takze w trybie live) — lacze USB-OTG/ECU nie jest przerywane
  przy bezczynnosci.
  Symulator (0.9.91): odtwarza zarejestrowana jazde z assets/sim_ride.bin
  (6371 probek, tabela 0x10, oryginalne dt, petla) zamiast sztucznych faz.
  Ekran live (0.9.92): kolejnosc parametrow RPM, Prędkość, TPS, MAP, Wtrysk, Zapłon,
  ECT, IAT, Akumulator, Paliwo, Spalanie L/100, Próbki; usuniety licznik probek pod
  wykresem; wybieralna lewa (domyslnie RPM) i prawa wartosc wykresu.
  Poprawka (0.9.93): naprawione formatowanie etykiet lewej osi wykresu (crash przy
  starcie w 0.9.92).
  Poprawki (0.9.94): pauza w odtwarzaniu sesji zatrzymuje probki natychmiast;
  suwak pod wykresem dziala od razu po wczytaniu sesji (przewijanie do dowolnego
  miejsca, takze na koniec, zatrzymuje odtwarzanie); usuniety dolny prawy komunikat
  pod wykresem, wykres wyzszy w pionie (236 dp) i wieksza czcionka osi (12 sp).
  Lista wartosci (0.9.95): kolejnosc wyboru wartosci osi lewej i prawej zgodna
  z lista parametrow live: RPM, Prędkość, TPS, MAP, Wtrysk, ECT, IAT, Akumulator,
  Paliwo, Spalanie.
  Osie i import (0.9.96): wybór wartości osi wykresu zapamiętywany po wyjściu
  z programu; menu ⋮ → „Importuj sesję…” — plik .hvfr udostępniony z Windows
  lub innego telefonu trafia do Historii sesji (import nie nadpisuje istniejącej
  sesji, plik spoza formatu jest odrzucany).
  Historia i zakładki (0.9.97): przełączenie zakładki nie przerywa odtwarzania
  sesji; import przeniesiony do okna Historii sesji (przycisk „Importuj” na
  górnym pasku obok „Zamknij”); połączenie z ECU/symulatorem kończy replay.
  Spalanie (0.9.98): „Paliwo (L/h)” i „Spalanie (L/100)” scalone w jedną pozycję
  „Spalanie” — przy prędkości 0 w L/h, przy prędkości > 0 w L/100 km; na wykresie
  obie serie zostają osobno (oś nie może zmieniać jednostek w trakcie).
  Utrata ECU (0.9.99): po 5 kolejnych nieudanych odczytach auto-rozłączenie
  (z zapisem sesji) i status „Utracono połączenie z ECU — sprawdź kabel”.
  Status (0.9.100): „ECU nie odpowiada (zapłon OFF lub kabel) — sesja zapisana”
  — wyłączenie zapłonu to normalne zakończenie sesji (telefon pod siedzeniem).
  Autoconnect (0.9.101): przerwa do 3 min = ta sama sesja płynie dalej po
  powrocie zapłonu (self-heal, status „ECU nie odpowiada (zapłon OFF?)”);
  powyżej 3 min sesja zapisana i auto-reconnect co ~10 s dopóki kabel wpięty
  (nowa sesja startuje sama po włączeniu zapłonu); „Rozłącz”/wypięcie kabla
  zatrzymuje próby.
  Autoconnect w Ustawieniach (0.9.102): opcja „Autoconnect (połączenie po
  podłączeniu kabla)" (domyślnie wł.) — podłączenie kabla lub start aplikacji
  samo rozpoczyna łączenie i ponawia próbę aż do zapłonu ON; nieudane połączenie
  ręczne też przechodzi w ponawianie; wyłączenie opcji zatrzymuje próby.
  Autoconnect ciągły (0.9.103): pasek górny robi się czerwony od razu, gdy ECU
  przestaje odpowiadać (również w okresie łaski 3 min), a odczyt live kończy się
  szybciej (2 próby x 300 ms); auto-rozłączenie po 3 min nie zatrzymuje już prób —
  supervisor połączenia działa niezależnie od sesji i ponawia co ~10 s, dopóki
  kabel jest wpięty; wypięcie kabla zapisuje sesję od razu, a „Rozłącz” zatrzymuje
  próby.
  Log komunikacji sesji (0.9.104): menu „Log komunikacji” pokazuje log
  ostatniej sesji (lub bieżącej live), a nie całej aplikacji; każda sesja ma
  osobny plik `session_<id>.comm.log` od wake/init do rozłączenia. Historia
  sesji ma przycisk „Log” dla wybranej sesji; odtwarzanie sesji również
  przełącza log na tę sesję, a „■ Stop” pod wykresem przywraca log ostatniej
  sesji. Starsze sesje bez pliku są filtrowane z `app_debug.log` po czasie
  trwania sesji.
  Podsumowanie i krok ramki (0.9.105): w Historii sesji przycisk
  „Podsumowanie” pokazuje statystyki przejazdu (prędkość średnia/max,
  spalanie średnie/max w L/100 km lub L/h, TPS średnie/max, dystans, czas
  przejazdu, maksymalne przyspieszenie). W odtwarzaniu sesji po Pauzie po
  lewej i prawej stronie wykresu pojawiają się strzałki ◀/▶ do krokowego
  przewijania próbek (ramek) w tył i w przód.
  TPS maks. 100% (0.9.106): dekodowanie live przycina TPS do 0–100%
  (pełne otwarcie może dać surowe 162–164 = 101,3–102,5%); starsze pliki
  .hvfr z TPS > 100% są korygowane przy wczytaniu, nowe zapisy też są
  ograniczane do 100%; podsumowanie, replay, pełny log i wykres korzystają
  z poprawionych wartości.
  Podsumowanie RPM + wykresy mediany (0.9.107): podsumowanie sesji pokazuje
  RPM średnie i maksymalne; pod statystykami są poziome wykresy mediany
  (min–max, Q1–Q3, mediana, średnia) dla prędkości, RPM, spalania, TPS
  i przyspieszenia.
  Poprawka Podsumowania (0.9.108): usunięto wysypywanie przy otwieraniu
  podsumowania (jednostka „%” na wykresie TPS była interpretowana jako
  znacznik formatu) oraz wyśrodkowano znaczniki wykresu przy min = max.
  Wykresy po kliknięciu (0.9.109): podsumowanie pokazuje same statystyki;
  kliknięcie nazwy wartości rozwija większy wykres rozkładu z osią wartości
  (podziałka i siatka, wąsy min–max, pudełko Q1–Q3, mediana, średnia, opis
  liczb pod osią); ponowne kliknięcie zwija.
  Krzywa w czasie (0.9.110): rozwinięty wykres rysuje próbki sesji jako
  krzywą w czasie (wypełnienie pod krzywą), z pionową osią wartości po
  lewej i poziomą osią czasu na dole (m:ss); przerwy (postój dla spalania
  L/100 km) dzielą krzywą na odcinki, długa sesja jest próbkowana do ok.
  320 punktów z zachowaniem ekstremów.
  Wyraźniejsza siatka i tryb ciemny (0.9.111): linie podziału wykresu live
  są jaśniejsze i grubsze (siatka 50% bieli, ramka pełna biel); w Ustawieniach
  dodano przełącznik „Tryb ciemny” (ciemny motyw całej aplikacji, zapamiętywany
  w preferencjach, działa od razu bez restartu).
  Podsumowanie — więcej miejsca (0.9.112): okno przepisane z AlertDialog na
  własne Dialog+Surface; przycisk „Zamknij” jest w nagłówku po prawej,
  treść zajmuje do ~94% wysokości ekranu w poziomie (~90% w pionie) i zawija
  się do krótszej treści; szczególnie w poziomie znacznie mniej przewijania.
  Szare kolory zamiast fioletu (0.9.113): domyślne fiolety Material (primary/
  secondary/tertiary) zamienione na odcienie szarości w obu motywach — jasny
  fiolet przycisków w trybie ciemnym → jasna szarość (ciemny tekst), ciemny
  fiolet w trybie jasnym → grafitowa szarość (biały tekst); powierzchnie bez
  fioletowego odcienia. Kolory funkcjonalne (niebieski/zielony/pomarańczowy/
  czerwony, kolory krzywych) bez zmian.
  Wybór wartości live (0.9.114): Ustawienia mają sekcję „Wartości na żywo” —
  checkboxy 10 wartości (RPM, Prędkość, TPS, MAP, Wtrysk, Zapłon, ECT, IAT,
  Akumulator, Spalanie), maks. 8 naraz (pozostałe wyłączone przy limicie),
  licznik „Próbki” zawsze widoczny; wybór zapamiętywany (prefs `live_cells`),
  kolejność ekranowa stała (`ui/LiveCells.kt`: ORDER/DEFAULT/enabled/toggle);
  domyślnie bez IAT i Akumulatora.
  Styl ekranu LIVE (0.9.115): Ustawienia mają sekcję „Styl ekranu LIVE” —
  4 układy do wyboru (Klasyczny / Duże liczby / Paski / Łuki), zapamiętywane
  (prefs `dashboard_style`, `ui/DashboardStyle.kt` + `ui/DashboardGauges.kt`).
  Style „gauge” pokazują RPM (czerwony) i prędkość (biały) jako duże
  wskaźniki na czarnym tle nad pozostałymi wartościami; wiersze wartości
  pomijają wtedy RPM i prędkość (żeby się nie dublowały), licznik Próbki
  zostaje. Duże wskaźniki czytają tę samą próbkę co wiersze (pauza/replay
  zamraża je razem z wykresem). Rysowanie łuków na Canvas; paski na
  zaokrąglonym torze; frakcje i teksty z czystego GaugeMath (testy JVM).
  Zakładka Kokpit (0.9.116): nowa zakładka „Kokpit” (między LIVE a DTC) —
  po wejściu galeria 4 pełnoekranowych dashboardów do wyboru (Sport — dwa
  wielkie łuki RPM/prędkość z kolorami stref zielony/żółty/czerwony,
  Cyfrowy — wielkie liczby, Paski — duże paski RPM/prędkość/TPS/MAP,
  Kompakt — łuk RPM + wielka prędkość + paski ECT/paliwa). Po wyborze
  dashboard wypełnia ekran (czarne tło), pasek statusu telefonu zostaje;
  przycisk „Zmień” wraca do galerii; wybór zapamiętywany (prefs
  `cockpit_style`, `ui/Cockpit.kt`). Na dole pasek ECT/TPS/MAP/akumulator/
  spalanie; brak połączenia = podpowiedź „Połącz z ECU”. Wskaźniki czytają
  próbkę odtwarzania, gdy replay aktywny.
  Skaner tabel (0.9.117): nowa zakładka „Skaner” (🔍) — port Windows
  „Skaner tabel”: pełne skanowanie 0x00–0xFF z paskiem postępu, podglądem
  surowych odpowiedzi w trakcie (czcionka mono, zaznaczanie/kopiowanie),
  licznikiem „Odpowiada: X/256” i udostępnianiem raportu jako JSON/TXT
  (FileProvider, `core/TableScan.kt`). Skan działa też na symulatorze;
  zrywanie sesji w trakcie = re-init + 1 ponowna próba na tabelę (jak
  w Windows); pętla live czeka na ioLock i wraca automatycznie po skanie.
  Cel: polowanie na nieudokumentowane pola ECU (bieg, poziom paliwa)
  przez porównanie zrzutów zrobionych w różnych stanach motocykla.
  Skaner w menu (0.9.118): zakładka 🔍 usunięta — „Skaner tabel…” weszło
  do menu ⋮ (obok „Log komunikacji”) jako pełnoekranowe okno z nagłówkiem
  i „Zamknij”; skan działa w tle również po zamknięciu okna (postęp i
  wynik wracają po ponownym otwarciu). Wynik każdego skanu trafia do logu
  aplikacji ([SCAN] 0xNN na tabelę + znaczniki START/KONIEC), więc
  „Wyślij na serwer” niesie kompletny raport; kolejne wysyłki tworzą na
  serwerze nowe pliki z timestampem (nic się nie nadpisuje poza
  latest.log). Żądanie użytkownika: tryb LIVE pokazuje z powrotem
  WSZYSTKIE wybrane wartości jako zwykłe wiersze — styl ekranu LIVE
  z 0.9.115 (duże liczby/paski/łuki) usunięty; wskaźniki graficzne
  zostały wyłącznie w zakładce Kokpit.
  Kokpit „Tachometr” (0.9.119): nowy styl w galerii Kokpitu — segmentowy
  łuk obrotomierza w stylu motocyklowych zegarów (240°, 12 segmentów
  ×1000 obr/min, wypełnienie bursztynowe do bieżących obrotów, czerwona
  strefa 10-12k, podziałka cyfrowa z podświetlonym tysiącem), wielka
  prędkość w środku łuku, na dole pasek: ECT, ŚREDNIE spalanie bieżącego
  bufora (L/100 w ruchu, L/h na postoju; Σpaliwo/Σprędkość) i zegar
  (odświeżany co sekundę). Bez wskaźnika biegu — do czasu realnego
  odczytu z ECU (skaner tabel). `ui/CockpitRace.kt`.
  Skaner — wysyłka na serwer (0.9.120): przycisk „Wyślij na serwer”
  w Skanerze — raport (TXT z nagłówkiem APP-ID i etykietą skanu) leci
  tym samym kanałem co logi do `/android/upload_log.php` (nowy plik
  z timestampem; nic nie nadpisuje poza latest.log). Pole „Etykieta
  skanu” (np. N, 1, paliwo pełny) pozwala jednoznacznie oznaczyć zrzuty
  robione w garażu (inna sieć — bez Messengera); etykieta trafia też do
  znacznika START w logu aplikacji.
  REALNY BIEG z ECU (0.9.121): analiza wysłanych skanów (9 raportów,
  N/biegi 1-6) wykazała, że tabela 0xD1 (6 B) zawiera pozycję bębenka:
  bajt[2] = 01/03/06/05/02/04 dla biegów 1-6 i 07 dla luzu (mapowanie
  nieuporządkowane — czujnik 7-przewodowy; potwierdzone także przy
  silniku off). Aplikacja dopytuje 0xD1 co 5. cykl pętli live
  (`HondaEcu.readGearPayload`, dekodowanie `core/GearPos.kt`) i pokazuje
  bieg: komórka „Bieg” w LIVE (zawsze widoczna, obok „Próbki”) oraz
  boks po lewej w kokpicie Tachometr. Co ~30 cykli log [GEAR]
  (rpm/prędkość/bajt) do walidacji mapowania na realnej jeździe.
  Bonus ze skanów: 0xD1 bajt[0] = stan sprzęgła (01 wciśnięte), bajt[4]
  = silnik pracuje; 0x20 bajt[0] bit0 = silnik on/off. Poziom paliwa
  nie występuje w K-Line (do potwierdzenia skanem przy niższym stanie
  baku).
  REJESTRACJA BIEGU w sesjach (0.9.122): próbki zapisują bajt biegu
  (klucz "gear" w samples.json — format .hvfr wstecznie zgodny; stare
  sesje bez klucza = „—" w replay), replay pokazuje bieg z nagrania;
  komórka LIVE/replay czyta bieg z oglądanej próbki.
  REJESTRACJA NIEZNANYCH DANYCH (0.9.122): pętla live co 30. cykl
  odczytuje rotacyjnie nierozkodowane tabele (0xD0, 0x60, 0x70, 0x20,
  0xD1) i zapisuje surowy payload do logu aplikacji ([RAW] 0xNN: hex,
  każda tabela co ~2,5 min) — po jeździe porównanie z poziomem paliwa
  i stanami rozszyfruje kolejne pola bez sesji skanera w garażu.
  Symulator odpowiada na 0xD1 (luz).
  KOKPIT „CYFROWY” 1:1 (0.9.123): przepisany wg grafiki SVG od
  użytkownika (gemini-svg) — szeroki segmentowany pasek RPM (0-12 ×1000)
  z gradientem cyan→żółty→czerwony i poświatą, cyfrowy odczyt RPM
  (monospace, cyan), gigantyczna prędkość na środku, boks „BIEG” z
  realnym biegiem z 0xD1 (po prawej), dolny rządek: DYSTANS / ŚREDNIA
  PRĘDKOŚĆ / TEMP. ECT (dystans i średnie liczone z próbek sesji —
  replika pokazuje odtworzony fragment). Statystyki z próbek sesji
  (SampleRecord.ts) zamiast bufora — także w Tachometrze (średnie
  spalanie z pełnej sesji/replayu).
  KOKPIT „CYFROWY” — poprawki 1:1 (0.9.124): cała grafika rysowana na
  Canvas w układzie współrzędnych SVG 960×440 (teksty kotwiczone po
  linii bazowej, więc nic się nie rozjeżdża); dolny rządek DYSTANS /
  ŚREDNIA PRĘDKOŚĆ / TEMP. ECT trafił na swoje miejsce (w 0.9.123 był
  rysowany na górze, na pasku RPM); karta „Cyfrowy” w wyborze kokpitu
  pokazuje miniaturę prawdziwego dashboardu (zamiast ogólnych pasków);
  przycisk „Zmień” widoczny jako ciemna pigułka; statystyki dystansu
  i średniej prędkości w `session/TripStats.kt` (reguła trapezów, odstępy
  próbek ograniczone do 10 s; L/100 dla dystansu > 1 km) z testami
  `TripStatsTest` (5); w live statystyki liczone też z bufora, gdy zapis
  sesji jest wyłączony. Testy: 97/97.
  KOKPIT PEŁNOEKRANOWY (0.9.125): gdy w zakładce Kokpit wybrany jest
  dashboard, górny pasek (połączenie/status) i dolne zakładki są ukryte,
  a dashboard zajmuje cały ekran (bez marginesów). Powrót do wyboru
  stylu: przycisk „Zmień" (prawy górny róg) albo systemowy Back — paski
  wracają i pokazuje się wybór kokpitu.
  WYGŁADZANIE PRĘDKOŚCI (0.9.125): `ui/SpeedSmoother.kt` — wykładnicza
  średnia ruchoma (stała czasowa 0,35 s: ~90% kroku w ~0,8 s) + histereza
  wyświetlanej liczby 0,75 km/h, więc migotanie 61/62/61/62 znika, a
  realne przyspieszanie/hamowanie jest śledzone szybko; pierwsza próbka,
  przerwa > 1 s (pauza, seek replayu, ponowne połączenie) lub cofnięty
  czas → skok do surowej wartości. Dotyczy wszystkich kokpitów (żywo
  i replay; replay przenosi teraz `ts` próbki); LIVE i wykres zostają
  surowe (diagnostyka). Testy `SpeedSmootherTest` (8).
  ŚREDNIE SPALANIE W „CYFROWYM" (0.9.125): dolny rządek ma teraz cztery
  kolumny: DYSTANS | ŚREDNIA PRĘDKOŚĆ | ŚREDNIE SPALANIE | TEMP. ECT
  (separatory x=250/490/730). Spalanie średnie: L/100 km (gdy dystans
  > 1 km) albo L/h (średni przepływ, gdy krótszy dystans) — z `TripStats`
  (`avgFuelLh`); Tachometr liczy średnie spalanie z tego samego źródła.
  KOKPIT „CYFROWY" — DOMYŚLNY, BEZ LICZB RPM, SPALANIE L/100 W RUCHU (0.9.126):
  - „Cyfrowy" jest domyślnym kokpitem (brak/nieznane `cockpit_style` →
    `CockpitStyle.fromPref` = `DIGITAL`); zapisany wybór użytkownika nadal
    ma pierwszeństwo, a „Zmień" pokazuje wybór stylu.
  - zniknął liczbowy odczyt RPM (RPM / liczba / OBR/MIN) — zostaje sam
    segmentowany pasek obrotów z podziałką 0-12; jego gradient zaczyna
    zmieniać kolor już od 5000 obr/min (`DigitalRpm`: cyan do 5000,
    żółty ~7200, pomarańczowo-czerwony ~10200, czerwień 12000).
  - spalanie: **L/100 km zawsze gdy prędkość > 0** (także na dystansie
    < 1 km), a L/h tylko na postoju (0 km/h) — `TripStats.fuelReadout`
    (gdy brak jeszcze przedziału próbek, liczy z chwilowego przepływu);
    ten sam wybór jednostki w Tachometrze.
  - ekran nie gaśnie w trybie kokpitu (pełnoekranowy dashboard):
    `FLAG_KEEP_SCREEN_ON` dopóki kokpit jest aktywny (obok odczytu/wgrywania
    ROM i połączenia z prawdziwym ECU).
  - odtwarzanie z historii startuje automatycznie (play): `ReplayEngine.open`
    ustawia `playing = true` od próbki 1; przy starcie resetowane jest też
    wygładzanie prędkości.
  - Testy: 112/112 (`DigitalRpmTest` 3, `TripStatsTest` 8, `CockpitStyleTest` 3).
  AKTUALIZACJE Z KANAŁU ROBOCZEGO (0.9.127): buildy robocze sprawdzają
  `http://88.156.223.110/android/draft/manifest.json` (potem oficjalny jako
  fallback, gdy oficjalna wersja jest nowsza); buildy oficjalne
  (`gradle -PupdateChannel=official`) tylko oficjalny manifest. Kanał jest
  wbudowany w APK (`BuildConfig.UPDATE_CHANNEL` + znacznik
  `HVFR-UPDATE-CHANNEL:…`), `publish_android.py` weryfikuje zgodność kanału
  APK z `--channel`; `User-Agent` testerów ma sufiks `-draft`, a okno
  aktualizacji pokazuje „kanał testowy — draft”. `Updater.manifestUrls`,
  `Updater.newestUpdate` + 3 nowe testy `UpdaterTest`. Testy: 115/115.
  TEMP. ZNOWU NA GÓRZE, WARTOŚĆ POD SŁUPKIEM (0.9.139): etykieta „TEMP."
  wróciła na górę paska temperatury, wartość liczbowa (bez „+") pod słupkiem
  — czcionka nieco cieńsza (Bold zamiast ExtraBold). Zmiana pozycyjna/tekstowa
  (Canvas, bez nowych testów; 145/145). Dodatkowo **numeryczne RPM na lewo
  od prędkości** (x=250, wspólna linia bazowa y=265): mniejsza czcionka
  (64 px, `FontWeight.ExtraBold`, stałe cyfry `drawFixedDigits`) kolorowana
  `GaugeColors.rpmArgb(rpm)` — tym samym kolorem co aktualne wypełnienie
  paska obrotów (brak próbki → „—").
  TEMP. NUMERYCZNIE NA GÓRZE, ETYKIETA NA DOLE, BEZ „+" (0.9.138): w pasku
  temperatury wartość liczbowa („82°C", bez znaku „+" — format `%.0f°C`)
  jest nad słupkiem, a etykieta „TEMP." pod słupkiem (zamiana miejsc).
  Zmiana wyłącznie pozycyjna/tekstowa (Canvas, bez nowych testów; 145/145).
  KOKPIT 0.9.137: (1) **zerowa prędkość natychmiast** — `SpeedSmoother.push`
  dla raw = 0 ustawia 0 od razu (koniec sesji z historii / postój nie zostawia
  już „1 km/h" na wskaźniku — brak ogona EMA+hysterezy, test
  `SpeedSmootherTest` 9); (2) **wypełnienie paska RPM w tych samych
  przerwach co tło** — zamiast ciągłego paska zapalone segmenty rysowane są
  w tym samym wzorze 16/22 co ciemne kreski tła (obie warstwy: poświata
  i pełny kolor), Canvas-only bez nowych testów; (3) **paleta temperatury
  jak w obrotach** — `GaugeColors.TEMP_STOPS`: cyan (≤10 °C, dół słupka) →
  zielony → żółty (70 °C) → pomarańczowy → czerwony (100 °C) → ciemna
  czerwień (110 °C, góra słupka) zamiast niebieski→żółty→czerwony; dotyczy
  segmentów słupka, cyfr pod słupkiem (`TempBar.topSegmentArgb`) i fallbacku
  `tempArgb`; zaktualizowane `GaugeColorsTest` i `TempBarTest`. Razem 145/145.
  ŚREDNIE SPALANIE ODŚWIEŻANE CO 5 s (0.9.136): dolne pole „ŚREDNIE
  SPALANIE" aktualizuje się najwyżej raz na 5 s (`ReadoutGate<T>` —
  uogólniona bramka z `AverageSpeedGate`, plik `ui/ReadoutGate.kt`;
  `AverageSpeedGate` = alias `ReadoutGate<Double>`, zachowanie bez zmian).
  Pierwsza wartość po starcie sesji / wyzerowaniu / zmianie trybu pojawia
  się od razu; zmiana jednostki L/100 ↔ L/h (ruch ↔ postój) jest częścią
  klucza bramki, więc nowy odczyt widać natychmiast, a potem liczba trzyma
  się 5 s. Testy `ReadoutGateTest` (3); razem 144/144.
  KOLOR CYFR TEMPERATURY = ZAPALONY SLUPEK (0.9.135): temperatura liczbowo
  pod słupkiem używa koloru **aktualnie najwyższego zapalonego segmentu**
  (`TempBar.topSegmentArgb`) — zmienia się skokowo co 10 °C razem ze słupkiem
  (82 °C = kolor segmentu 80 °C, 79,9 °C = kolor segmentu 70 °C), zamiast
  płynnej skali. Poniżej 10 °C (nic nie zapalone) kolor zimnego niebieskiego
  segmentu 0; brak próbki → „—" jak dotąd. Test `TempBarTest` (5);
  razem 141/141.
  BIEG ODSUNIĘTY OD WSKAŹNIKA TEMPERATURY (0.9.134): skrzynka „BIEG"
  przesunięta 30 px w lewo (rect 690..830 zamiast 720..860, środek x=760) —
  odstęp od pionowego słupka temperatury (lewa krawędź 872) rośnie z 12 do
  42 px. Zmiana wyłącznie pozycyjna (brak nowych testów; 140/140 bez zmian).
  ZEROWANIE LICZNIKÓW PRZEZ DOTKNIĘCIE (0.9.133): na „Cyfrowym" dotknięcie
  dowolnego z trzech pól dolnego rzędu (DYSTANS, ŚREDNIA PRĘDKOŚĆ, ŚREDNIE
  SPALANIE) otwiera okienko potwierdzenia „Wyzeruj / Anuluj"; po
  potwierdzeniu ten licznik liczy się od nowa od tego momentu (od razu
  „0.0", potem narastająco z nowych próbek), pozostałe pola bez zmian.
  `ui/TripCounters.kt`: `TripCounter` (DISTANCE / AVG_SPEED / FUEL),
  `TripResets` (niezmiennicze znaczniki czasu `ts` per licznik), `since`
  (próbki od znacznika), `tripCounterAt` (trafienie w kolumny: x 40..250 /
  250..490 / 490..920, y 340..440). Live zeruje od bieżącego czasu, replay
  od próbki aktualnie pokazanej; nowa sesja live/replay czyści znaczniki
  (`remember(cockpitStatsKey)`). Średnia prędkość po wyzerowaniu pokazuje
  „0.0" od razu (klucz bramki 3 s = sesja + znacznik zerowania), spalanie
  startuje od „0.0" z jednostką L/100 (w ruchu) lub L/h (na postoju).
  Teksty PL/EN w `L10n.EN` i `i18n.STRINGS`; testy `TripCountersTest` (7);
  razem 140/140.
  WSKAŹNIK TEMPERATURY PIONOWY, 11 SEGMENTÓW DO 110 °C (0.9.132):
  w „Cyfrowym" prawa kolumna nad dolnym rzędem to pionowy słupek
  temperatury płynu (`ui/TempBar.kt`): 11 segmentów po 10 °C (10..110 °C),
  wypełnianych od dołu w górę kolorami płynnej skali (niebieski →
  żółty 70 °C → czerwony 100 °C+), a **pod słupkiem** temperatura liczbowo
  („+82°C", kolor wg skali). Usunięte pole „TEMP. ECT" z dolnego rzędu;
  dolny rządek ma teraz 3 kolumny (DYSTANS | ŚREDNIA PRĘDKOŚĆ | ŚREDNIE
  SPALANIE, separator x=730 usunięty, średnie spalanie wyśrodkowane
  w szerszej kolumnie). Segmenty: 0..11 = `floor(ect/10)` z ograniczeniem
  do 0..11, ponad 110 °C zapala wszystkie. Testy `TempBarTest` (4);
  razem 133/133.
  WYBÓR MODELU ECU W MENU — AUTO PO IDENTYFIKATORZE KALIBRACJI (0.9.163-VFR1200X_test):
  bajty 0–4 tabeli 0x00 (ECM ID) to identyfikator kalibracji ECU: VFR800F
  (38770-MJM) = `01017A0103`, VFR1200X (38770-MGH-N12) = `08017D0101` (inne
  warianty N12: `08017D0301`). Nowy moduł `EcuProfiles` (profile = nazwa,
  znane calidy, kolejność tabel live): przy połączeniu aplikacja czyta ECM ID,
  rozpoznaje profil po calid i sonduje tylko tabele tego profilu (VFR800F:
  0x11/0x17/0x13/0x10, VFR1200X: 0x16/0x66); nieznany calid → sonda wszystkich
  znanych tabel + klasyfikacja po znalezionej tabeli. W menu ⋮ jest pozycja
  **„Model ECU…”** z wyborem: **Auto (zalecane)** / VFR800F (RC79) /
  VFR1200X Crosstourer (MGH); wybór jest zapamiętywany i działa od następnego
  połączenia (wymuszenie profilu pozwala np. na celowy tryb diagnostyczny).
  Dialog pokazuje też, co wykryto przy ostatnim połączeniu (nazwa profilu +
  calid); log CONN zapisuje rozpoznanie, a **zaraz po połączeniu na ~3 s
  pojawia się okienko „Rozpoznano sterownik"** (profil + calid + tabela live
  lub tryb diagnostyczny; znika samo lub po OK). Kolejne modele Hondy dodajemy
  wpisem w `EcuProfiles.KNOWN` (menu i auto-detekcja podchwytują same).
  Testy `EcuProfilesTest` (5), `UnknownEcuTest` (5, z wymuszonym profilem);
  razem 179/179.
  HISTORIA — ZMIANA NAZWY I BLOKADA PRZED USUNIĘCIEM, KOMPAKTOWA LISTA (0.9.176-VFR1200X_test):
  lista bardziej kompaktowa (mniejsze odstępy, bez linii „ECM: …”), pozioma
  linia rozdzielająca wyraźniejsza (2 px, pełny kontur). Kliknięcie etykiety
  sesji otwiera okno z **nazwą własną** (zapisywana w metadanych .hvfr —
  `SessionStore.rename`, podróżuje z udostępnionym plikiem) oraz
  **blokadą przed usunięciem** (kłódka 🔒 zamiast kosza, usunięcie zablokowane;
  blokada lokalna dla telefonu, przechowywana w ustawieniach). Testy
  `SessionTest` (+1 rename); razem 195/195.
  ROM ZAPIS — BLOKADA DLA NIEZWERYFIKOWANYCH ECU (0.9.180-VFR1200X_test):
  po próbie zgrywania ROM na VT1300CT zablokowane jest **Wgrywanie ROM**
  dla profili innych niż VFR800F (RC79, live 0x10) i nieznanych ECU:
  dotknięcie „Wgraj ROM” pokazuje komunikat **„Wgrywanie ROM — funkcja
  w przygotowaniu… może trwale uszkodzić ECU”** (symulator bez zmian).
  Odczyt ROM pozostaje dostępny (nieinwazyjny; na niezweryfikowanych ECU
  kończy się błędem security).   NOWY MODEL: VT1300CT — AUTOMATYCZNA OBSŁUGA LIVE (0.9.179-VFR1200X_test):
  skan pełny z 27.12 (VT1300CT, calid 01007B0402): live w tabeli 0x11
  (20 B) o layoucie IDENTYCZNYM z VFR800F — dekoder 0x11 potwierdzony na
  silniku off (TPS 0,51 V, ECT 13 °C, IAT 11 °C, MAP 970 mbar, BAT 12,0 V,
  zapłon 0°) + bliźniak 0x61 (+0x50), 0xD0 (14 B), 0xD1 (biegi, bajt[0]=03).
  Profil VT1300CT dodany do „Model ECU…” (rozpoznanie po calid), detektor
  znajduje 0x11 automatycznie. Testy `EcuProfilesTest` (+asercja VT1300CT);
  razem 198/198.
  WI-FI: WYBÓR SIECI PRZY PIERWSZYM POŁĄCZENIU (0.9.189-VFR1200X_test):
  „Połącz przez Wi-Fi” otwiera wybór sieci (ustawienia Wi-Fi) przy
  pierwszym użyciu i po powrocie zapamiętuje SSID mostka
  (wifi_bridge_ssid/wifi_bridge_set) — kolejne kliknięcia łączą się od razu.
  LTE POZOSTAJE AKTYWNE (0.9.192-VFR1200X_test):
  proces aplikacji jest przypinany do zwalidowanej sieci LTE
  (bindProcessToNetwork) na czas sesji Wi-Fi — ruch aplikacji nie
  trafia na martwe AP; dla innych aplikacji decyduje ustawienie
  systemowe (np. Samsung: „Dane komórkowe zawsze aktywne”).
  HTTP PO SIECI Z INTERNETEM (0.9.191-VFR1200X_test):
  `HttpNet` wiąże wysyłkę logów/sesji i sprawdzenie aktualizacji do
  zwalidowanej sieci nie-Wi-Fi (LTE) — działa nawet w trakcie sesji
  na AP mostka bez internetu; bez takiej sieci fallback na domyślną.
  WI-FI: GNIAZDO WIĄZANE DO INTERFEJSU WI-FI (0.9.190-VFR1200X_test):
  TcpTransport tworzy socket przez socketFactory sieci Wi-Fi
  (ConnectivityManager) — gdy AP mostka nie ma internetu, Android nie
  wysyła ruchu na LTE (z logu: prób z /192.168.1.84 i /10.168.133.151
  zamiast z sieci mostka).
  FOREGROUND SERVICE + MOSTEK WI-FI (0.9.188-VFR1200X_test):
  - aktywna sesja żyje we foreground service (`LiveLinkService`, typ
    connectedDevice) z powiadomieniem i partial wakelockiem — wygaszony
    ekran, odebrana rozmowa ani inna aplikacja nie przerywają nagrywania
    (Android 13+ pyta raz o powiadomienia); bez FGS Android 12+ zamraża
    proces w tle i połączenie K-Line umiera,
  - nowy transport Wi-Fi: menu ⋮ → „Połącz przez Wi-Fi” — telefon dołącza
    raz do otwartego AP mostka „HONDA-KLINE”, aplikacja łączy się z
    192.168.4.1:35000 (TCP, zero-byte wake, TCP_NODELAY); bez parowania
    i bez uprawnienia BLUETOOTH_CONNECT; ostatnio używany transport
    (Wi-Fi/BT) jest zapamiętywany i używany przy starcie i w nadzorcy
    ponawiania; w sesji przez mostek telefon nie ma internetu — wysyłka
    logów/sesji wraca po rozłączeniu (telefon sam wraca na LTE),
  - firmware mostka Wi-Fi: tools/esp32_kline_bridge_wifi (AP + TCP,
    przelot na Serial2 10400 8N1; okablowanie L9637D bez zmian).
  AUTOPOLĄCZENIE BLUETOOTH (0.9.187-VFR1200X_test):
  - po uruchomieniu aplikacja sama łączy się z zapisanym mostkiem BT,
  - nadzorca BT ponawia próbę co 5 s, aż ECU odpowie (włączenie zapłonu),
  - połączenie przez USB ma priorytet: zrywa BT i zatrzymuje ponawianie
    (manualDisconnect też zatrzymuje),
  - nieudana próba zamyka gniazdo SPP (ESP32 przyjmuje jedno połączenie).
  WYSYŁKA LOGU — FALLBACK NA PEŁNY LOG Z DYSKU (0.9.185-VFR1200X_test):
  wysyłka z widoku przefiltrowanego po sesji (log komunikacji/log sesji bez
  wpisów) wysyła zamiast symbolu zastępczego **pełny log z dysku**
  (`app_debug.log`) — żeby diagnoza błędów (np. połączenia BT) nie traciła
  szczegółów. `AppLogger.uploadToServer`:
  textOverride krótszy niż 400 znaków → wysyłany jest pełny log z dysku.
  PRZYKŁADOWA SESJA W HISTORII (0.9.175-VFR1200X_test; poprawka 0.9.178):
  w APK jest wbudowana prawdziwa 15-minutowa jazda VFR800F (RC79, sesja
  z 20.12, pierwsze 40 próbek wycięte na życzenie — 6331 próbki, etykieta
  „PRZYKŁAD”). Przy pierwszym starcie aplikacji kopiuje się do historii
  (plik `session_1.hvfr`, **stałe id 1** — od 0.9.178; wcześniej użyto
  id oryginału i na telefonie autora sesja „nie pojawiała się”, bo plik
  o tym id już istniał), żeby można było od razu wypróbować Odtwarzanie /
  Podsumowanie / Udostępnianie bez motocykla. Usunięta przez użytkownika
  nie wraca (flaga `sample_session_v2_added`; nieudana kopia ponawiana
  przy następnym starcie). Logika kopii w `session/SampleSession.kt`;
  asset `sample_session.hvfr`. Testy `SampleSessionTest` (2); razem
  194/194 (licznik wg 0.9.175).
  KOKPIT — SEPARATOR ZA ZEGAREM PRZY PRZYCISKU, POLA RÓWNOMIERNIE (0.9.174-VFR1200X_test):
  separator za zegarem przesunięty bliżej przycisku podsumowania (x=870),
  a cztery pola rozmieszczone równomiernie na powstałym obszarze 40–870
  (po ~207 px): DYSTANS 40–248 | ŚREDNIA PRĘDKOŚĆ 248–455 | ŚREDNIE
  SPALANIE 455–663 | ZEGAR 663–870; strefy dotyku zaktualizowane.
  KOKPIT — DOLNY RZĄD PO KOREKCIE Odstępstw I SEPARATOR ZA ZEGAREM (0.9.173-VFR1200X_test):
  pole DYSTANS węższe (40–187) i wszystkie wartości **wyśrodkowane**
  w kolumnach; data w kaflu zegara rysowana mniejszą czcionką (30f) i
  wyśrodkowana — nie nachodzi już na separator; **NOWY separator pionowy
  za polem zegara** (x=815, przed przyciskiem podsumowania). Granice:
  DYSTANS 40–187 | ŚREDNIA PRĘDKOŚĆ 187–385 | ŚREDNIE SPALANIE 385–583 |
  ZEGAR 583–830 | przycisk 895–958; separatory 187/385/583/815; strefy
  dotyku zaktualizowane.
  HISTORIA — WIERSZ SESJI: NAZWA+NUMER, DATA STARTU, CZAS TRWANIA (0.9.177-VFR1200X_test):
  wiersz sesji pokazuje teraz: **nazwę (pogrubioną, w zwykłym kolorze —
  bez zielonego) z unikalnym numerem sesji (#id)**, pod nią jedną linię:
  **data rozpoczęcia z godziną · czas trwania sesji** (MM:SS / H:MM:SS,
  liczone ze znaczników started/ended; „w toku” liczy na bieżąco) ·
  próbki • DTC. Testy `SessionFmtTest` (3); razem 198/198.
  POŁĄCZENIE PRZEZ BLUETOOTH — MOST ESP32 + L9637D (0.9.182-VFR1200X_test):
  nowy transport **Bluetooth Classic SPP**: telefon ↔ ESP32 (SPP,
  „HONDA-KLINE”) ↔ L9637D ↔ K-Line 10400 bps. Menu ⋮ → „Połącz przez
  Bluetooth” → wybór sparowanego mostka (zapisany MAC, uprawnienie
  BLUETOOTH_CONNECT na Androidzie 12+). Wake przez metodę „80×0x00”
  (BREAK niewykonalny po SPP). Firmware mostka + podłączenie:
  `tools/esp32_kline_bridge/` i `docs/ESP32-KLINE-BRIDGE.md`. Uwaga:
  adaptery rodziny ELM327 (VLinker MC+ i inne) nie przepuszczaj surowych
  ramek Hondy. Testy `BtSppTransportTest` (2); razem 200/200.
  KOKPIT — KOMUNIKAT „POŁĄCZ Z ECU” CZYTELNY (0.9.172-VFR1200X_test):
  komunikat „Połącz z ECU, aby zobaczyć wskaźniki” (bez połączenia) leciał
  wprost na narysowane pola deski i był nieczytelny. Teraz przy braku danych
  cała deska jest przygaszona (przezroczystość ~35%), a komunikat jest na
  środku ekranu w solidnej ciemnej kapsule.
  KOKPIT — ZEGAR W DOLNYM RZĘDzie OBOK DYSTANS/ŚREDNIA PRĘDKOŚĆ/ŚREDNIE SPALANIE (0.9.170-VFR1200X_test):
  po zgłoszeniu przeprojektowane: zegar to nie nakładka na dole, tylko **4.
  kafel dolnego rzędu deski cyfrowej**, obok DYSTANS | ŚREDNIA PRĘDKOŚĆ |
  ŚREDNIE SPALANIE. Kolumny rozmieszczone
  równomiernie (DYSTANS 40–242, ŚREDNIA PRĘDKOŚĆ 242–445, ŚREDNIE SPALANIE
  445–647, ZEGAR 647–850), strefy dotyku
  w `TripCounters.kt` zaktualizowane, **pionowe separatory pól** na nowych
  granicach (0.9.171 — po 0.9.170 stały na starych pozycjach 250/490 i
  wyglądały jak zniknięte), poprawione odstępy w poziomie. Data
  separatory pól** przestawione na nowe granice (0.9.171 — po 0.9.170
n  stały na starych pozycjach 250/490 i wyglądały jak zniknięte). Data
  w kaflu **bez dnia tygodnia** (0.9.171 — „sob, 26.12.2026” nachodziło
  na sąsiednie pole). **Przycisk podsumowania przesunięty w prawy róg**
  (ikona 914–946, strefa dotyku 895–958). Kafel cyklicznie
  zmienia treść po dotknięciu: **GODZINA** (HH:MM:SS, co sekundę) → **DATA**
  (d.MM.yyyy) → **CZAS PRZEJAZDU** (od początku sesji) →
  GODZINA; etykieta kafla mówi, co akurat pokazuje. Nakładka z 0.9.169
  usunięta. Testy `CockpitClockTest` (4) + strefy dotyku w `TripCountersTest`;
  razem 192/192.
  KOKPIT — ZEGAR NA DOLE: GODZINA / DATA / CZAS PRZEJAZDU (0.9.169-VFR1200X_test):
  na dole Kokpitu jest teraz klikalna linia zegara: **godzina** (HH:MM:SS,
  odświeżana co sekundę) → po kliknięciu **data** (skrócony dzień tygodnia +
  d.MM.yyyy, w języku aplikacji) → po kliknięciu **aktualny czas przejazdu**
  (od rozpoczęcia sesji: MM:SS, powyżej godziny H:MM:SS) → kliknięcie wraca do
  godziny. Czas przejazdu liczony z próbek sesji (nagrywanej lub odtwarzanej);
  bez zapisu sesji pokazuje okno bufora live (~9 min). Testy `CockpitClockTest`
  (4); razem 192/192.
  VFR1200X (DCT) — POPRAWKA MIGANIA 1/N PRZY POŚLIZGU SPRZĘGŁA (0.9.167-VFR1200X_test):
  pierwsza jazda na 0.9.166 pokazała, że wskaźnik miga 1↔N zależnie od
  obrotów: 1. bieg DCT startuje przez poślizg sprzęgła, więc stosunek
  RPM/km-h rośnie wraz z obrotami (87–118 w ruchu, do ~200 przy pełzaniu).
  Teraz stosunek ≥ 80 = zawsze 1. bieg, próbki między klastrami trzymają
  ostatni bieg, N tylko na postoju (< 5 km/h). Testy `DctGearTest` (3);
  razem 188/188.
  VFR1200X (DCT) — BIEG Z RPM/PRĘDKOŚĆ + PRĘDKOŚĆ I ECT Z JAZDY (0.9.166-VFR1200X_test):
  trzy logi jazdy (D/S/MT, 3460 próbek) rozstrzygnęły: bieg DCT **nie jest
  dostępny** na K-Line (0xD1 bajt[2]=0 zawsze), za to **0xD0 bajt[1] = tryb
  DCT (D=0, MT=1, S=2)**. Aplikacja pokazuje więc bieg liczony z proporcji
  RPM/prędkość (jak GIpro DS): stałe 1.≈91,0 / 2.≈68,7 / 3.≈52,5 / 4.≈44,2 /
  5.≈38,7 / 6.≈35,2 obr/km zmierzone z klastrów; próbki między klastrami
  (zmiana biegu) odrzucane, postój → N. Z tabeli 0x16 zdekodowano dodatkowo
  **prędkość** (bajt[20], km/h — 0 na postojach, do 94 km/h w S) i **ECT**
  (bajt[12]−40; 28→71 °C w trasie, spójne z NTC [11]). Bieg w sesji .hvfr
  zapisywany w kodach bajtów VFR800F (GearPos), rebuild go zachowuje.
  Testy `DctGearTest` (3), `SessionRawTest` (13); razem 185/185.
  VFR1200X (38770-MGH) — DEKODOWANIE TABELI 0x16 Z LOGU JAŁOWEGO (0.9.164-VFR1200X_test):
  821 ramek 0x16 z pracującego silnika (AP-ID d83d2b25, 0.9.162) pozwoliły
  zdekodować layout: struktura odpowiada VFR800F 0x10 z ogonem przesuniętym
  o +7 — potwierdzone ✅ RPM [0–1] (jałowy 1381–2293), akumulator [19]×0,1 V
  (11,7 V off → 13,9–14,3 V), wtrysk [21–22] u16 (2,4–4 ms jałowego), zapłon
  [23] (0° off, 13–30° jałowy); ◐ MAP [15]/[16]×10 mbar (1000 mbar = atmosfera)
  i TPS [2]/[3] (0,47 V, ~7 % luzu). Spalanie liczone jak w VFR800F. Pozostałe
  bajty ([4–14], [20], [24–25]) i prędkość — z kolejnej jazdy; 0x66 okazała
  się zamrożonym snapshotem (freeze frame), 0xD1[4] = flaga pracy silnika.
  Pełna tabela w `docs/KLINE-TABLES.md` §8.1–8.2.
  VFR1200X (38770-MGH) — WYKRYWANIE TABELI LIVE 0x16 (0.9.162-VFR1200X_test):
  realny skan pełny 2026-12-26 (ECU 38770-MGH-N12, „1200X 2016 DCT", Keihin
  SH7058, K-Line PGM-FI) pokazał 7/256 tabel: 0x00 ECM ID 10 B (bajty 0–4 =
  identyfikator kalibracji `08017D0101`), **live 0x16 i 0x66 (26 B)**, O2
  0x21/0x71 (6 B, 2 sondy), 0xD0 (20 B), 0xD1 bieg (6 B, DCT). Aplikacja
  dopisuje 0x16/0x66 do kandydatów tabeli live (na końcu — VFR800F dopasowuje
  swoje tabele najpierw, więc jego zachowanie bez zmian): po połączeniu status
  pokazuje „tabela 0x16", a surowe payloady 0x16 (co próbkę), 0x66, 0x21,
  0x71, 0xD0, 0xD1 (rotacyjnie co ~4,5 s) trafiają do sesji .hvfr — z logu
  jazdy zdekodujemy pełny układ 26 bajtów (na razie wstępnie: RPM [0–1],
  TPS_V [2] = 0,47 V jak VFR800F, TPS % [3]; reszta = 0). ECU MGH bez 0x16
  nadal wchodzi w tryb diagnostyczny ze skanerem. Testy `UnknownEcuTest` (4,
  na wirtualnym ECU z prawdziwych bajtów skanu); razem 174/174.
  FILTR BIEGÓW TEŻ PRZY ODTWARZANIU STARYCH SESJI (0.9.161-VFR1200X_test):
  sesje nagrane przed filtrem (0.9.157 i starsze) mają w próbkach SUROWY bajt
  0xD1 — odtwarzanie pokazywało więc wciąż „1 → 3 → 2" i „—". Teraz
  `SessionRebuild` przepuszcza zapisane bajty biegu przez `GearFilter` także
  w ścieżce legacy (brak raw_tables); sekwencje już przefiltrowane (0.9.158+)
  przechodzą bez zmian, sesje Windows (bez gear) są nietknięte. Symulacja na
  sesji 21:16 z 25.12 (1348 próbek): 0 niedozwolonych przejść (wcześniej
  m.in. 1 → 3 → 2 przy zmianie 1→2). Testy `SessionRawTest` (12); razem
  173/173.
  JEDEN PRZYCISK „LOG SESJI" — PEŁNY LOG Z LOGIEM KOMUNIKACJI I WYSYŁKĄ NA SERWER (0.9.160-VFR1200X_test):
  w historii sesji zniknął osobny przycisk „Log" (podgląd logu komunikacji).
  Teraz: **Log sesji** otwiera jeden widok z pełnym logiem sesji — dane
  (metadane, zdarzenia DTC, tabela próbek z kolumną gear) + **surowe ramki
  TX/RX tej sesji** (sekcja „LOG KOMUNIKACJI (ramki TX/RX)"), z przyciskiem
  „Wyślij na serwer" (wysyła właśnie ten połączony tekst z nagłówkiem APP-ID)
  oraz „Plik .hvfr" (udostępnienie surowego pliku sesji do importu).
  **Udostępnij** w wierszu sesji zapisuje i udostępnia ten sam połączony log
  jako plik TXT (`hvfr_log_<id>_<ts>.txt`). `FullLog.buildCombined()` skleja
  obie części; dla starych sesji bez logu komunikacji sekcja pokazuje „(brak)".
  Menu ⋮ → „Log komunikacji" nadal pokazuje log całej aplikacji (bez zmian).
  Testy `SessionRawTest` (10); razem 171/171.
  PEŁNY SUROWY ZAPIS SESJI I PRZETWARZANIE PRZY ODTWARZANIU (0.9.159-VFR1200X_test):
  sesja .hvfr zapisuje teraz pełne surowe payloady tabel ECU odczytane w trakcie
  jazdy (tabela live, 0xD1 co 5. cykl, rotacyjne tabele 0xD0/0x60/0x70/0x20/0xD1 co
  30 cykli) w `raw_tables.json` (`{ts, table_id, payload}` — format zgodny z
  Windows; `meta.json raw_tables` = liczba wpisów). Odtwarzanie (Replay,
  podsumowanie jazdy, pełny log TXT) nie korzysta już tylko z zapisanych
  przetworzonych próbek: `SessionRebuild` ponownie dekoduje surowe payloady
  (0x10/0x11/0x13/0x17), liczy spalanie, przycina TPS i przepuszcza 0xD1 przez
  filtr biegów, a wynikiem zastępuje próbki tylko w pamięci (zapisany plik bez
  zmian). Stare sesje (bez `raw_tables`) i pliki Windows działają jak dotąd
  (fallback na zapisane próbki); `raw_tables.json` z timestampami tekstowymi
  (skany Windows) jest bezpiecznie pomijany. Pełny log TXT ma dodatkową kolumnę
  `gear`. Testy `SessionRawTest` (8); razem 169/169.
  WSKAŹNIK BIEGU — FILTR STANÓW PRZEJŚCIOWYCH (0.9.158-VFR1200X_test):
  logi diagnostyczne 0.9.156 z 25.12 (21:16 i 17:08, silnik OFF, próby zmian
  biegów) pokazały, że ECU w tabeli 0xD1 zwraca w trakcie zmiany biegu
  chwilowe kody czujnika pozycji bębenka: `0x06` (kod 3. biegu) przy zmianie
  1→2 (na ekranie skok „1 → 3 → 2"), `0x04` (6.) przy 3→4, `0x01` przy 4→5,
  `0x00` (wszystkie styki rozwarte) dający „—" zamiast biegu, a przy
  szybkim przekładaniu dół/góra także jednokrotkowe mignięcia sąsiednich
  biegów. Fizyczna kolejność bębenka to 1–N–2–3–4–5–6. Nowy
  `GearPos.GearFilter` (czysty Kotlin, testowalny): `0x00`/nieznane bajty
  są ignorowane (ostatni bieg zostaje na ekranie — koniec z „—" w trakcie
  jazdy), zmiana sąsiednia (lub 1↔2 bez N, bo N jest zbyt krótki do
  próbkowania) akceptowana od razu, a skok o 2+ pozycje jest odrzucany
  jako przejściowy — akceptowany dopiero po 2,5 s stabilnego odczytu
  (`JUMP_HOLD_MS`), po czym wskaźnik dochodzi do niego o jeden bieg na
  odczyt (nigdy nie przeskakuje). Filtr działa w pętli live
  (`MainActivity`: `GearPos.GearFilter()` na bajcie[2] z 0xD1); `[GEAR]` w
  logu ma teraz też surowy bajt `rawGear=` (diagnostyka). Symulacja na
  obu logach: zero niedozwolonych skoków na ekranie (w surowych odczytach
  było 23 i 27 przejść ze skokiem o 2+ pozycje lub przez `0x00`). Testy
  `GearFilterTest` (10); razem 161/161.
  VFR1200X — POŁĄCZENIE W TRYBIE DIAGNOSTYCZNYM (0.9.157-VFR1200X_test):
  gdy po wake/init żadna znana tabela live VFR800F (0x10/0x11/0x13/0x17)
  nie odpowie poprawnym rozmiarem (np. VFR1200X Crosstourer — logi
  0.9.153: wszystkie cztery `02 05 71 xx` z pustym payloadem), aplikacja
  **nie przerywa połączenia** błędem „no supported live table found”.
  `HondaEcu.detectLiveTableOrNull()` zwraca `null`, sesja zostaje w trybie
  diagnostycznym (`connected=true`, `liveTable=null`): pętla live nie
  dekoduje próbek, tylko podtrzymuje łącze odczytem 0x00 co 1 s (bez
  zapisu próbek), a **Skaner tabel 0x00-0xFF działa** — w zakładce skanera
  pokazuje się informacja o trybie diagnostycznym. Status połączenia:
  „połączono (USB, tryb diagnostyczny — brak znanej tabeli live; otwórz
  Skaner tabel)” PL/EN (`L10n.connectedStatus` z `table=null`). Nowy klucz
  PL/EN „Tryb diagnostyczny: ECU nie ma znanej tabeli live — skan
  0x00-0xFF nadal działa.” (`L10n.EN`, `i18n.STRINGS`
  `scanner.unknown_ecu_hint`). Testy `UnknownEcuTest` (3): połączenie z
  nieznanym ECU, pełny skan 256 tabel (odpowiada 5: 0x00/0x16/0x21/0xD0/
  0xD1) i symulator nadal wykrywany jako 0x11; razem 151/151.
  PODSUMOWANIE JAZDY — ETYKIETY W 2 WIERSZACH (0.9.156): w pojedynczych
  kafelkach (przyspieszenie/opóźnienie/dystans/czas) etykieta łamie się
  zawsze na dwa wiersze (nazwa nad kwalifikatorem — „Przyspieszenie" /
  „maksymalne"), także w poziomie gdzie kafle są szerokie. Zmiana
  wyłącznie UI (bez nowych testów; 148/148).
  BIEG N NA ZIELENONO W KOKPICIE (0.9.155): na "Cyfrowym" litera luzu "N"
  świeci się na zielono (0xFF30D158, z zieloną poświatą — jak kontrolka N
  w Hondzie); biegi 1-6 pozostają cyan. Zmiana wyłącznie UI (bez nowych
  testów; 148/148).
  SKANER TABEL — RAPORT TRWALE ZAPISANY (0.9.154): skan zawsze zapisuje
  raport: (1) automatycznie do plików `filesDir/scans/scan_YYYYMMDD_HHMMSS
  .json` i `.txt` (zostaje 20 najnowszych skanów), (2) ostatni raport,
  etykieta i podsumowanie trafiają do preferencji i są **przywracane po
  restarcie aplikacji** (Udostępnij/Wyślij na serwer działają dalej).
  Podsumowanie skanu dodaje wyjaśnienie „puste = tabela nie istnieje
  w ECU" (249 pustych z 256 to norma — ECU odpowiada tylko na istniejące
  tabele; w zebranych skanach odpowiadały 0x00, 0x10, 0x20, 0x60, 0x70,
  0xD0, 0xD1 i wartości różniły się między skanami). Nowe klucze PL/EN
  „puste = tabela nie istnieje w ECU" (`L10n.EN`, `i18n.STRINGS`
  `scanner.empty_hint`). Zmiana logiki zapisu (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY — PION/POZIOM + POPRAWKI (0.9.153): **opóźnienie
  maksymalne pokazywane z minusem** (wartość = min przyspieszeń, np.
  „-3.42 m/s²"); nagłówek kafla spalania skrócony do jednej linii
  („SPAL. L/100" / „SPAL. L/h" — nowy klucz „SPAL." → EN „FUEL");
  rozmieszczenie zależne od orientacji: **pion = 2 kolumny × 4 rzędy**
  (prędkość | RPM, TPS | spalanie, przyspieszenie | opóźnienie, dystans |
  czas — szersze kafle), **poziom = 4 kolumny × 2 rzędy**; kafle mają
  stałą wysokość rzędu (fillMaxHeight), treść wyśrodkowana. Angielskie
  tłumaczenia: „Consumption" zastąpione „Fuel" (live.fuel,
  summary.avg_fuel, summary.max_fuel, summary.chart_fuel, L10n „Spalanie",
  „Średnie spalanie", „Spalanie maksymalne"). Zmiany UI/i18n (bez nowych
  testów; 148/148).
  PODSUMOWANIE JAZDY — PEŁNY EKRAN (0.9.152): dialog na **całym ekranie**
  (rzędy kafli rozciągnięte równomiernie, treść wyśrodkowana w kaflu —
  wartości bliżej środka, nie przy krawędziach); etykiety wyraźniejsze
  (jasniejszy szary 0xFF8B95A5, 12–13 sp); **wróciły DYSTANS i CZAS
  PRZEJAZDU** — rząd 2 ma teraz 4 kafle: Przyspieszenie maks. |
  Opóźnienie maks. | Przejechany dystans | Czas przejazdu. Opóźnienie
  liczone jako `|min(przyspieszeń)|` — **zawsze bez minusa** (formatowana
  wartość dodatnia). Zmiana wyłącznie UI (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY — 4 KOLUMNY + OPÓŹNIENIE (0.9.151): cztery kolumny
  kafli parami (śr. nad maks.): PRĘDKOŚĆ (km/h) | RPM (obr/min) | TPS (%)
  | SPALANIE (L/100 lub L/h — jednostka w nagłówku kafla, liczby większą
  czcionką 16 sp); poniżej rząd 2-kaflowy: **Przyspieszenie maksymalne |
  Opóźnienie maksymalne** (największe ujemne przyspieszenie z rozkładu,
  wartość dodatnia) — kafle wyrównane do wysokości. Usunięte płaskie kafle
  DYSTANS/CZAS (zgodnie z prośbą). Nowy klucz PL/EN „Opóźnienie
  maksymalne" (`L10n.EN` + `i18n.STRINGS` `cockpit.tile_max_decel`).
  Zmiana wyłącznie UI (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY PRZEPROJEKTOWANE (0.9.150): **jeden kafel = jedna
  wartość** (mała szara etykieta nad dużą jasną liczbą, wyśrodkowane) —
  11 kafli w siatce 3 kolumn (rzędy: prędkość śr./maks. + RPM śr.; RPM
  maks. + spalanie śr./maks.; TPS śr./maks. + przyspieszenie maks.; na
  końcu rząd 2-kafelkowy DYSTANS | CZAS PRZEJAZDU wypełniający szerokość —
  żadnego pustego kafla), **bez wartości MED.** (zgodnie z historią: tylko
  średnie i maksymalne w wierszach). Zmiana wyłącznie UI (bez nowych
  testów; 148/148).
  PODSUMOWANIE JAZDY — WARTOŚCI JAK W HISTORII (0.9.149): usunięte
  bezsensowne minimum (prędkość/rpm zawsze spadało do 0/obiegu biegu
  jałowego) i kwartyle — każdy kafel pokazuje **dokładnie te wartości co
  podsumowanie sesji w historii**: ŚR. (wiersz), MED. (nagłówek wykresu),
  MAKS. (wiersz). Układ: rząd 1 = PRĘDKOŚĆ | RPM | SPALANIE, rząd 2 = TPS |
  PRZYSPIESZENIE (pod RPM) | DYSTANS, rząd 3 = CZAS — 3 wiersze na kafel,
  całość mieści się na jednym ekranie (nic nie wystaje poza ekran).
  Zmiana wyłącznie UI (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY — WSZYSTKIE PARAMETRY (0.9.148): kafelki węższe,
  3 w rzędzie; każdy metryk (PRĘDKOŚĆ | RPM | SPALANIE / TPS |
  PRZYSPIESZENIE | — / DYSTANS, CZAS) pokazuje pełny zestaw z podsumowania
  historii: **ŚR., MIN., Q1, MED., Q3, MAKS.** — te same liczby co wiersze
  i linie rozkładu wykresów w historii (`MetricSpread` z `RideCharts`,
  `formatMetricValue`). Przyspieszenie w środku drugiego rzędu — zaraz pod
  RPM. Zmiana wyłącznie UI (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY — KAFELKI NA JEDNYM EKRANIE (0.9.147): wszystkie
  wartości z podsumowania sesji z historii są teraz jako **kafelki w siatce
  2 kolumny** (4 rzędy, wszystko mieści się na jednym ekranie bez
  przewijania): rząd 1 = PRĘDKOŚĆ (śr./maks.) | RPM (śr./maks.), rząd 2 =
  SPALANIE (śr./maks.) | PRZYSPIESZENIE (maks. — **zaraz pod RPM**),
  rząd 3 = TPS (śr./maks.) | DYSTANS (razem), rząd 4 = CZAS PRZEJAZDU.
  Kafelki w stylu skrzynki „BIEG" (GBOX_BG + GBOX_STROKE, zaokrąglenie 14),
  pod-etykiety „ŚR." / „MAKS." / „RAZEM" (PL/EN: AVG./MAX./TOTAL — nowe
  klucze `L10n.EN` + `i18n.STRINGS` `cockpit.tile_*`). Zmiana wyłącznie UI
  (bez nowych testów; 148/148).
  DROBNE POPRAWKI KOKPITU (0.9.146): (1) etykieta „BIEG" tłumaczona na
  angielski („GEAR") — była rysowana jako stały tekst bez `L10n.tr`;
  (2) przycisk podsumowania w dolnym rzędzie to teraz **same trzy poziome
  kreski bez ramki**; (3) okno podsumowania jazdy: wszystkie wiersze na
  jednym ekranie (kompaktowe odstępy, bez przewijania), **przyspieszenie
  maksymalne zaraz pod blokiem RPM** (kolejność: prędkość śr./maks., RPM
  śr./maks., przyspieszenie maks., spalanie śr./maks., TPS śr./maks.,
  dystans, czas). Zmiany wyłącznie UI (bez nowych testów; 148/148).
  PODSUMOWANIE JAZDY Z DASHBOARDU (0.9.145): w dolnym rzędzie „Cyfrowego"
  po prawej od ŚREDNIEGO SPALANIA jest teraz ikona podsumowania (ciemna
  ramka jak przy „BIEG", trzy szare linie — styl liczników); dotknięcie
  otwiera `RideSummaryDialog` (nowy plik `ui/RideSummaryDialog.kt`) —
  podsumowanie **aktualnej jazdy** (live albo odtwarzany fragment w replay,
  zliczone `RideSummaryCalc.compute` raz na otwarcie): te same parametry co
  podsumowanie sesji z historii (prędkość śr./maks., RPM śr./maks., spalanie
  śr./maks. L/100 km lub L/h, TPS śr./maks., dystans, czas przejazdu,
  przyspieszenie maksymalne) — **bez wykresów**, w stylu dashboardu
  (ciemny gradient BG_TOP→BG_BOTTOM, cyanowy tytuł „Podsumowanie jazdy",
  szare etykiety, jasne wartości, cienkie separatory, przycisk „Zamknij").
  Strefa dotyku `summaryButtonAt` (x 855..945, y 345..438), kolumna
  ŚREDNIE SPALANIE skrócona do x≤850 (dotknięcie ikony nie zeruje spalania).
  PL/EN: nowe klucze „Podsumowanie jazdy" w `L10n.EN` + `i18n.STRINGS`
  (`cockpit.ride_summary`). Testy `TripCountersTest` (8: strefy);
  razem 148/148.
  PRZYSPIESZENIE WIĘKSZE + WIĘKSZY ODSTĘP (0.9.144): wartość przyspieszenia
  nad obrotami większą czcionką (38 px zamiast 30, jednostka 19 px zamiast
  16) i wyżej — większy odstęp od cyfr RPM (linia bazowa y=184 zamiast 198).
  PRZYSPIESZENIE NAD OBROTAMI (0.9.143): nad numerycznymi obrotami (x=140)
  mała wartość przyspieszenia (30 px, biała) z jednostką „m/s²" (16 px,
  szara). Czyste `GaugeMath.accelMs2(samples, windowSec=2.0, maxGapSec=10.0)`:
  ostatnia próbka vs najnowsza spróbka sprzed ≥2 s (okno zamiast próbek
  następczych — ECU skacze 1 km/h ≈ 1,9 m/s² przy 150 ms, okno uspokaja
  odczyt); null gdy sesja młodsza niż okno lub przerwa/seek > 10 s
  (jak `TripStats.MAX_DT`), ujemne przy hamowaniu. Działa w live i replay
  (próbki odtwarzanego fragmentu). Brak próbki → „—". Testy
  `GaugeMathTest` (4); razem 147/147.
  OKNO AKTUALIZACJI — „ZAMKNIJ" NIE NACHODZI (0.9.141): wszystkie przyciski
  okna (Sprawdź aktualizacje / Pobierz-Zainstaluj / Pomiń tę wersję /
  Zamknij) są teraz ułożone **pionowo w jednym slocie** `confirmButton`
  (wyrównane do prawej) — M3 układa sloty `confirmButton` i `dismissButton`
  obok siebie, więc szeroka kolumna sprawiała, że „Zamknij" nachodziło na
  pozostałe przyciski. Zmiana wyłącznie układu (bez nowych testów; 145/145).
  RPM JESZCZE BARDZIEJ W LEWO (0.9.142): numeryczne obroty i etykieta „RPM"
  przesunięte z x=240 na **x=140** — bliżej lewej krawędzi (lewa krawędź
  typowych 4 cyfr ~x=59, 5 cyfr ~x=38; prawa krawędź ~x=242, prędkość od
  ~x=363 — bez kolizji). Razem z 0.9.141 w jednej wersji 0.9.142 (145/145).
  RPM WYŚRODKOWANE + JEDNOSTKA (0.9.140): numeryczne obroty przesunięte
  na środek między lewą krawędzią ekranu a prędkością (x=240), pod nimi
  mała etykieta „RPM" (jak „KM/H" pod prędkością — KMH_GRAY, rozstrzelenie).
  PRĘDKOŚĆ WYŚRODKOWANA LEWO-PRAWO (0.9.131): widoczne cyfry prędkości są
  wyśrodkowane na środku ekranu (x=480) — 1 cyfra na środku, 2 cyfry po obu
  stronach środka, 3 cyfry symetrycznie (`DigitCells.offsets`); puste wiodące
  komórki nie są rysowane, więc np. „42" nie jest już przesunięte w prawo.
  Odstępy między cyframi bez zmian (stałe koła). Testy: 129/129
  (`DigitCellsTest` 6).
  PRĘDKOŚĆ ZERO POKAZYWANA JAKO „0" (0.9.130): na „Cyfrowym" prędkość
  nigdy nie pokazuje się jako kreska — przy braku próbki / postoju wyświetla
  się „0" (`GaugeMath.speedText(speed: Int?)`, 3 cyfrowe koła: 0 w polu
  jedności). Testy: 128/128 (dopisany przypadek w `GaugeMathTest`).
  WYJŚCIE Z PEŁNEGO EKRANU KOKPITU PRZYCISKIEM WSTECZ (0.9.129): w trybie
  kokpitu systemowy Back wyłącza pełny ekran — wracają górny pasek menu
  i dolny pasek zakładek, dashboard „Cyfrowy" zostaje widoczny na zakładce
  Kokpit (w obszarze między paskami). Ponowne dotknięcie zakładki Kokpit
  włącza pełny ekran z powrotem. Testy: 128/128 (bez zmian).
  PŁYNNE KOLORY WSKAŹNIKÓW, STAŁE CYFRY, TYLKO „CYFROWY”, ZAKŁADKA „ROM”
  (0.9.128):
  - `ui/GaugeColors.kt` — płynne skale kolorów (interpolacja w HSV, żeby
    przejście było naturalne, a nie szare): temperatura płynu (ECT)
    niebieski (≤40 °C) → zielono-cyjanowy → żółty (70 °C) → pomarańczowy
    → **czerwony przy 100 °C**; obroty: cyan na luzie → zielony → **żółty
    ~5000 obr/min** → pomarańczowy → **czerwony ~10000 obr/min** → ciemna
    czerwień 12000 (stopnie paska w `DigitalRpm.stopFractions`:
    0 / 5000/12000 / 10000/12000 / 1).
  - „Cyfrowy": pasek RPM z nowymi punktami gradientu, cyfry podziałki
    10 na czerwono, 12 ciemnoczerwono; wartość TEMP. ECT zmienia kolor
    płynnie wraz z temperaturą.
  - STAŁE POZYCJE CYFR PRĘDKOŚCI: `ui/DigitCells.kt` (czyste JVM) +
    `ui/FixedDigits.kt` — liczba jest prawostronnie wyrównana w stałych,
    równych komórkach (3 koła prędkości), jak w mechanicznym liczniku:
    jedynki i dziesiątki zostają w tych samych miejscach przy 9 / 42 /
    142 km/h (wiodące komórki puste, liczba nie przesuwa się lewo-prawo).
    W „Cyfrowym" (Canvas) każda cyfra rysowana w środku swojej komórki
    (`DigitCells.CELL_EM` = 0,64 em).
  - ŚREDNIA PRĘDKOŚĆ ODŚWIEŻANA CO 3 s: `ui/AverageSpeedGate.kt` — pierwsza
    wartość pojawia się od razu, kolejne zmiany najwyżej raz na 3000 ms
    (nowa sesja live/replay zaczyna licznik od nowa); pozostałe pola
    (dystans, spalanie) aktualizują się jak dotąd z każdą próbką.
  - USUNIĘTE POZOSTAŁE DASHBOARDY: w zakładce Kokpit został tylko
    „Cyfrowy" — usunięte Sport, Tachometr, Paski, Kompakt, wybór kokpitu
    i przycisk „Zmień" (plik `CockpitRace.kt` usunięty, `Cockpit.kt`
    zawiera tylko `DigitalScreen`); zakładka Kokpit od razu jest
    pełnoekranowym „Cyfrowym", stary zapisany wybór w preferencjach jest
    ignorowany (`fromPref` zawsze zwraca `DIGITAL`), systemowy Back działa
    normalnie.
  - ZAKŁADKA „ROM": dolna zakładka i nagłówek panelu „ROM / Flash"
    zmienione na „ROM".
  - Testy: `GaugeColorsTest` (4), `DigitCellsTest` (5),
    `AverageSpeedGateTest` (4), zaktualizowane `DigitalRpmTest` (3)
    i `CockpitStyleTest` (3); razem 128/128.
- DTC (0.9.86): przyciski w dwóch rzędach (Odczytaj/Udostępnij obok siebie, Kasuj pełną
  szerokością) — brak przepełnienia rzędza przy etykietach PL/EN.
  mieści się w masce launchera); usunięta wypalona szachownica z narożników logo.

GPL-3.0-or-later.
