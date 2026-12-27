# Honda VFR800F (RC79) — tabele diagnostyczne K-Line (Keihin PEP/SPC)

**Dokumentacja reverse-engineering protokołu diagnostycznego Honda K-Line**
dla ECU Keihin 38770-MJM (rodzina PEP/SPC, 512 kB) montowanego w VFR800F RC79 (2014–2017).

- **Wersja dokumentu:** 2026-12-24
- **Aplikacja źródłowa:** [Honda Diagnostic Tool](https://github.com/sylwek1234/Honda-Diagnostic-Tool) (GPL-3.0-or-later)
- **Weryfikacja:** realne ECU VFR800F — logi jazdy, zrzuty A/B skanerem tabel (2026-12-24), sesje garażowe
- **Referencje:** [HondaECU](https://github.com/roccofz1/HondaECU) (GPL-3.0), [Honda Data Tables (gonzos.net, PDF)](https://gonzos.net/projects/wp-content/uploads/2015/09/Honda-data-tables.pdf)
- **Status pól:** ✅ zweryfikowane na realnym ECU · ◐ częściowo (skala niepewna) · ❓ nieznane

> **Jak czytać:** kolumna „bajt” = offset w **payloadzie** odpowiedzi (bez nagłówka ramki).
> Wszystkie wartości wielobajtowe są **big-endian**. Znaki ✓/⚠ oznaczają weryfikację pola.

---

## 1. Protokół (warstwa ramek)

| Element | Wartość |
|---|---|
| Warstwa fizyczna | K-Line (ISO 9141-1/2 single-wire), **10400 bps**, 8N1 |
| Wake | break 70 ms (K-Line low) → high 130 ms → `FE 04 72 8C` |
| Odpowiedź na wake | `0E 04 72 7C` |
| Init | `72 05 00 F0 99` → `02 04 00 FA` (tryb diagnostyczny) |
| Keep-alive | każde poprawne zapytanie podtrzymuje sesję; bez ruchu ECU zasypia (~1,2 s) |
| Zapytanie o tabelę | `72 05 71 TT CS` (TT = id tabeli) |
| Odpowiedź | `02 LEN 71 TT <payload> CS` (LEN = 3 + długość payloadu) |
| Checksum | `CS = (0x100 − (Σ bajtów ramki bez CS)) & 0xFF` |
| Tabela nie istnieje | odpowiedź `02 05 71 TT CS` (payload pusty) |
| Błędy ramek | ~1–3% w jeździe (pojedyncze przekłamania bajtów; sumy kontrolne łapią — patrz „0x14/0x90” w §7) |

Formaty liczbowe: `u16` = big-endian 16 bit; wartości „raw” wymagają przelicznika z tabeli poniżej.

---

## 2. Lista tabel odpowiedzi (VFR800F RC79, skan pełny 0x00–0xFF)

| Tabela | Rozmiar | Zawartość |
|---|---|---|
| **0x00** | 10 B | identyfikacja ECU (ECM ID) |
| **0x10** | 17 B | **dane live** — w pełni zdekodowana (§3) |
| **0x20** | 3 B | statusy (bit „silnik on/off” potwierdzony) (§4) |
| **0x60** | 17 B | odpowiada; zawartość stała w testowanych stanach — ❓ |
| **0x70** | 3 B | odpowiada; zawartość stała w testowanych stanach — ❓ |
| **0xD0** | 21 B | rozszerzone dane live — częściowo (§5) |
| **0xD1** | 6 B | **pozycja bębenka zmiany biegów / sprzęgło** (§6) — odkryte 2026-12-24 |
| 0x01–0x0F (poza 0x00) | — | puste |
| 0x11, 0x13, 0x17 | — | puste na tym ECU (na innych Hondach = tabele live wg HondaECU) |
| 0x12, 0x14–0x16, 0x18–0x1F, 0x22–0x5F, 0x61–0x6F, 0x71–0xCF, 0xD2–0xFF | — | puste |
| 0x90 | — | odpowiedzi widziane w logach = **uszkodzone ramki 0x10** (błąd 1 bitu w bajcie TT) |

> ⚠️ Ramka z błędnym bajtem TT przechodzi jako „inna tabela”, ale **suma kontrolna ją łapie** — patrz sekcja „Fałszywe tabele” w dalszej części (przykład: `02 16 71 14 …` = uszkodzone `02 16 71 10 …`).

---

## 3. Tabela 0x10 — dane live (17 B) ✅ w pełni zdekodowana

| Bajt | Pole | Przelicznik | Jednostka | Uwagi |
|---|---|---|---|---|
| 0–1 | RPM | u16 BE, raw = obr/min | obr/min | ✅ zgodne 1:1 z rewolucjami |
| 2 | TPS voltage | raw × 5/255 | V | ✅ |
| 3 | TPS (przepustnica) | raw ÷ 1,6 | % | ✅ raw może dać ~159% przy 0xFF — aplikacja przycina do 100% (pełne otwarcie = raw 162–164 = 101–102,5%) |
| 4 | ECT voltage | raw × 5/255 | V | ✅ |
| 5 | ECT (temp. cieczy) | raw − 40 | °C | ✅ (raw 0xFF → 215°C poza skalą czujnika) |
| 6 | IAT voltage | raw × 5/255 | V | ✅ |
| 7 | IAT (temp. dolotu) | raw − 40 | °C | ✅ |
| 8 | MAP voltage | raw × 5/255 | V | ✅ |
| 9 | MAP | raw × 10 | mBar | ✅ (jałowy ~250–300, pełny otwarty przepustnica ~900+) |
| 10 | ❓ unknown | — | — | stały/nieznany |
| 11 | ❓ unknown | — | — | stały/nieznany |
| 12 | Napięcie akumulatora | raw ÷ 10 | V | ✅ 12,2 V silnik off → 13,8–14,5 V przy pracującym (ładowanie) |
| 13 | Prędkość | raw | km/h | ✅ zgodna z jazdą (max obserwowane 187) |
| 14–15 | Czas wtrysku | u16 BE, raw ÷ 65535 × 265,5 | ms | ✅ jałowy ~2,5–3 ms; DFCO (wybieg) ≈ 0 |
| 16 | Kąt wyprzedzenia zapłonu | −64 + raw ÷ 255 × 127,5 | ° | ✅ |

**Wyliczane (aplikacja, nie z ECU):**
- spalanie chwilowe: `L/h = RPM × PW_ms × 2,78e-4` (stała K skalibrowana: 6000 obr ≈ 140 km/h ≈ 6 L/100 km),
- `L/100 = L/h ÷ prędkość × 100` (przy prędkości > 1 km/h),
- **bieg** — patrz tabela 0xD1 (§6).

**Uwaga o prędkości:** odczyt ECU jest o ~8–11% niższy niż prędkość wyliczona z nominalnych przełożeń skrzyni i opony 180/55-ZR17 — różnica nie wpływa na rozpoznanie biegu (wykorzystuje ten sam kanał prędkości); przed użyciem do dystansu zweryfikuj z GPS.

---

## 4. Tabela 0x20 — statusy (3 B) ◐

| Bajt | Pole | Wartości | Uwagi |
|---|---|---|---|
| 0 | statusy | **bit 0 = 1: silnik pracuje** (FC = off, FD = on — potwierdzone skanami) | ◐ pozostałe bity ❓; wg [Honda Data Tables] na innych modelach bajt statusu zawiera też „1=Neut/clutch, 0=gear, 3=kickstand” — **do weryfikacji na RC79** |
| 1 | ❓ (na innych modelach: STFT) | — | ❓ |
| 2 | ❓ (na innych modelach: heater O2) | — | ❓ |

---

## 5. Tabela 0xD0 — rozszerzone dane live (21 B) ◐ (mało zbadana)

| Bajt | Pole | Uwagi |
|---|---|---|
| 0–10 | ❓ | stałe/nieznane w testowanych stanach |
| 11 | flaga | 00 = silnik off, 01 = silnik pracuje (potwierdzone skanami) |
| 12–13 | ❓ u16 | zmienia się z pracującym silnikiem i zależnie od biegu (N=D5CB, 1=B3C2, 3=D4C0, 4=C3B8, 5=B4CE, 6=A3B0 przy jałowym) — ❓ możliwe parametry mapowania/trim |
| 14–19 | ❓ | ❓ |
| 20 | ❓ | 54 (jałowy N) / 4E–53 (jałowy w biegu) — lekko zależy od obrotów ❓ |

---

## 6. Tabela 0xD1 — bieg i sprzęgło (6 B) ✅ ODKRYCIE 2026-12-24

> **Znaczenie:** pozycja bębenka zmiany biegów z czujnika — ten sam sygnał,
> na którym opiera się fabryczny wskaźnik biegu w cyfrowych zegarach RC79.
> Rozpoznane metodą A/B: pełny skan 0x00–0xFF w kolejnych stanach (luz → 1…6,
> sprzęgło wciśnięte/puszczone, silnik jałowy i off) — bajt[2] przyjmuje
> dokładnie 7 stabilnych wartości.

| Bajt | Pole | Uwagi |
|---|---|---|
| 0 | statusy | **0x01 = sprzęgło wciśnięte**; 0x80 obserwowane przy silniku off (stan zapłonu?) ✅ |
| 1 | ❓ | stały (0x00 w skanach) |
| 2 | **POZYCJA BIEGÓW** | patrz mapa niżej ✅✅ |
| 3 | ❓ | stały |
| 4 | flaga silnika | **0x01 = silnik pracuje**, 0x00 = off ✅ |
| 5 | ❓ | stały |

**Mapa biegu (bajt 2 → bieg):**

| bajt[2] | 0x01 | 0x03 | 0x06 | 0x05 | 0x02 | 0x04 | 0x07 |
|---|---|---|---|---|---|---|---|
| **bieg** | 1 | 2 | 3 | 4 | 5 | 6 | **N (luz)** |

- Wartości **nie są kolejne** — czujnik biegu ma 7 osobnych linii (po jednej na pozycję),
  więc mapowanie zależy od kolejności przewodów na złączu ECU (por. VFR1200: 7 przewodów
  czujnika biegu do ECU, bieg do zegarów idzie osobną linią szeregową).
- Bajt jest aktualny **niezależnie od pracy silnika** (rozpoznany także przy silniku off)
  i od sprzęgła (bajt[0] śledzi sprzęgło osobno).
- **Kalibracja potwierdzona przez właściciela motocykla** (etykiety skanów = rzeczywiste biegi).
- Dowód (zrzuty A/B, bajt[2]):

| stan | RPM | bajt[2] |
|---|---|---|
| luz, silnik off | 0 | 07 |
| 2 bieg, silnik off | 0 | 03 |
| luz, silnik jałowy | 1730 | 07 |
| 1 bieg | 1866 | 01 |
| 3 bieg | 1851 | 06 |
| 4 bieg | 1843 | 05 |
| 5 bieg | 1934 | 02 |
| 6 bieg | 1697 | 04 |

**Stany przejściowe czujnika (2026-12-25, silnik OFF, zmiany biegów):** gdy
bębenek zatrzyma się między zapadkami (bieg nie wszedł), bajt[2] potrafi
zwrócić kod **innego** biegu — np. `0x06` („3") przy zmianie 1→2 dawał na
ekranie skok 1 → 3 → 2 — albo `0x00` (wszystkie styki rozwarte, na ekranie
„—"). Fizyczna kolejność bębenka: 1–N–2–3–4–5–6. Aplikacja filtruje odczyty
w `GearPos.GearFilter`: `0x00` jest ignorowane (zostaje ostatni bieg),
sąsiednia pozycja (także 1↔2) akceptowana od razu, a skok o 2+ pozycje
tylko po 2,5 s stabilności i dochodzi do niego krok po kroku.

---

## 7b. Inne ECU rodziny: VT1300CT (V-twin 1312 cc, Keihin 38770-MFR-673)

**Skan pełny 0x00–0xFF, 2026-12-27** (aplikacja 0.9.178). 7/256 tabel odpowiada:

| Tabela | Rozmiar | Payload (silnik off) | Zawartość |
|---|---|---|---|
| **0x00** | 10 B | `01 00 7B 04 02 01 00 00 00 00` | ECM ID — calid `01007B0402` (bajty 0–4) |
| **0x11** | 20 B | `00 00 1A 00 B3 35 B6 33 8E 61 FF FF 78 00 00 00 80 6E 48 C3` | **dane live — LAYOUT IDENTYCZNY z VFR800F 0x10** (RPM/TPS/ECT/IAT/MAP/BAT/SPD/INJ/IGN potwierdzone na silniku off; wartości: TPS 0,51 V, ECT 13 °C, IAT 11 °C, MAP 970 mbar, BAT 12,0 V, zapłon 0°) + 3 bajty ogona ([17–19], u nas mapowane jako IACV — do potwierdzenia) |
| **0x61** | 20 B | struktura j. w., inne wartości | bliźniak 0x11 (+0x50 — wzorzec par rodzinny) |
| **0xD0** | 14 B | `82 00 … 00` | bajt[0]=0x82 (znacznik rodziny) |
| **0xD1** | 6 B | `03 00 00 00 00 00` | tabela biegów istnieje (bajt[0]=0x03); kalibracja biegów wymaga jazdy |

**ROM: 256 kB, odczyt działa (27.12)** — security access przeszedł (ECU odpowiedział
na klucze, co ciekawe tekstami ASCII „I am” / „Fin.”), odczyt 512 kB padł po ~10,5 min
na 0x30000 (limit sesji ECU), odczyt 256 kB **ukończony**: checksuma `0x3FFF8` stored
`0x0E` = computed ✓, software ID **„MFRA105”** w 0x3FFDE, calid `01007B0402` w 0x211F1,
struktura: kod 0–144 kB, wymazane ~80 kB, blok końcowy z ID i sumą. Wgrywanie ROM
dla tego ECU pozostaje zablokowane (0.9.180).

Detektor aplikacji znajduje 0x11 automatycznie (20 B = rozmiar kandydata
0x11, sonda pierwszy). Profil VT1300CT (calid `01007B0402`) dodany 0.9.179.

---

## 8. Inne ECU rodziny: 38770-MGH (VFR1200X Crosstourer DCT)

**Skan pełny 0x00–0xFF, 2026-12-26 07:27** (aplikacja 0.9.161, ECU
**38770-MGH-N12**, motocykl „1200X 2016 DCT"; Keihin **SH7058**, K-Line
PGM-FI — protokół identyczny jak w §1, potwierdzone pierwszą próbą wake/init:
`FE 04 72 8C` → `0E 04 72 7C`, init OK za 1. podejściem). 7/256 tabel odpowiada:

| Tabela | Rozmiar | Payload (silnik OFF) | Zawartość |
|---|---|---|---|
| **0x00** | 10 B | `08 01 7D 01 01 01 00 00 00 00` | ECM ID — **bajty 0–4 = identyfikator kalibracji** (`08017D0101`; MCU Innovations podaje dla N12 calid `08017D0301`, software `MGHHA07`); VFR800F MJM ma tu `01017A0103` |
| **0x16** | 26 B | `00 00 18 0B 00 00 22 4F 04 04 06 B0 36 B5 34 93 64 FF FF 74 00 00 00 80 24 6B` | **dane live** — layout zdekodowany 2026-12-26 z logu jałowego (821 ramek); patrz tabela poniżej |
| **0x66** | 26 B | struktura j. w. | **zamrożona kopia** 0x16 (freeze frame): 3 odczyty w trakcie jałowego silnika identyczne bajt w bajt (bat 7,7 V, wtrysk 0) — **to nie jest strumień live**; odpowiednik +0x50 jak 0x17↔0x67 w capture K25 |
| **0x21** | 6 B | `FF 80 00 FF 80 00` | **2 sondy O2** po 3 B (o2_v=FF → 5 V na zimno, stft=0x80 → ~0 %, heater=0) — V4 ma 2 sondy |
| **0x71** | 6 B | `FF 80 00 FF 80 00` | bliźniak 0x21 (+0x50) |
| **0xD0** | 20 B | `82 00 … 27` | jak VFR800F 0xD0, ale **20 B** (nie 21) i bajt[0]=0x82 (K25 capture: 0x83) — do zdekodowania |
| **0xD1** | 6 B | `01 00 00 00 00 00` | tabela biegów **istnieje**, ale semantyka bajtów nieznana (DCT — brak bębenka; bajt[0]=0x01, bajt[2]=0x00); wymaga kalibracji jak §6 |

Tabele live VFR800F (0x10/0x11/0x13/0x17) są tu **puste** — aplikacja od
0.9.157 utrzymuje wtedy tryb diagnostyczny, a od **0.9.162** wykrywa 0x16
jako tabelę live (`LIVE_TABLE_CANDIDATES` = 0x11, 0x17, 0x13, 0x10, 0x16,
0x66 — VFR800F dopasowuje swoje tabele wcześniej).

### 8.1. Layout tabeli 0x16 (zdekodowany 2026-12-26, log jałowy 821 ramek)

Struktura **odpowiada VFR800F 0x10** z 7 dodatkowymi bajtami czujników przed
znacznikiem `FF FF` (ogon przesunięty o +7: BAT/SPD?/INJ/IGN = [19]/[20]/[21-22]/[23]):

| Bajt | Pole | Skala | Weryfikacja |
|---|---|---|---|
| 0–1 | **RPM** | u16 BE, raw = obr/min | ✅ jałowy 1381–2293, 0 = silnik off |
| 2 | **TPS_V** | /255×5 V | ✅ 0,47 V zamknięty gaz (identycznie jak VFR800F) |
| 3 | **TPS %** | /1,6 | ◐ ~7 % na luzie (ofset inny niż VFR800F) |
| 4–5 | ? | 0–9 | ❓ słabo skorelowane z RPM |
| 6 | IAT? (°C+40) | −8…−6 °C | ◐ stabilne = temperatura otoczenia; ❓ |
| 7 | ? | 0x4D–0x51 | ❓ |
| 8–10 | ? | 02–09 | ❓ |
| 11 | **ECT_V** (NTC — **maleje** przy rozgrzewaniu) | /255×5 V | ◐ 2,77→1,00 V w trasie; krzywa NTC inna niż VFR800F |
| 12 | **ECT** | −40 °C | ◐ 28→71 °C w trasie (spójne z [11]: [11]↓ gdy [12]↑) |
| 13–14 | ? | ~3,5 V / 0x33–35, prawie stałe | ❓ (2. tor czujnika gazu?) |
| 15 | **MAP_V** | /255×5 V | ◐ 2,88 V = atmosfera (jak VFR800F 0x94) |
| 16 | **MAP** | ×10 mbar | ◐ 1000 mbar silnik off = atmosfera; ~590 mbar zimny szybki jałowy |
| 17–18 | nieużywane | `FF FF` | ✅ jak VFR800F [10–11] |
| 19 | **Akumulator** | ×0,1 V | ✅ 11,7 V silnik off, 13,9–14,3 V przy pracy |
| 20 | **Prędkość** | km/h, raw | ✅ jazda 26.12: 0 na postojach, narastanie do 94 km/h (S); pełzanie DCT na luzie czyta 15–19 km/h |
| 21–22 | **Wtrysk** | u16 BE, /65535×265,5 ms | ✅ 2,4–4,0 ms na jałowym |
| 23 | **Zapłon** | −64 + raw/255×127,5° | ✅ 0° silnik off, 13–30° jałowy |
| 24–25 | ? | — | ❓ |

Spalanie liczone jak w VFR800F: L/h = RPM × PW_ms × K (2,78·10⁻⁴).

### 8.3. DCT — tryb i bieg (VFR1200X Crosstourer)

- **Tryb DCT w tabeli 0xD0 bajt[1]** (i bajt[2] podobnie): **D=0, MT=1, S=2** —
  potwierdzone trzema logami (13:56 D, 14:01 S, 14:05 MT, 26.12). 0xD0 jest
  żywa także w bajtach [0], [11–12] (u16, zmienna), [19].
- **Bieg w 0xD1 NIE JEST dostępny**: bajt[2] = 0x00 w wszystkich 975 ramkach
  trzech jazd (D/S/MT). Bajt[4] = 1 gdy silnik pracuje, 5 w trakcie obsługi
  sprzęgła/zmiany (S najczęściej), 0 gdy silnik off.
- **Bieg wyliczany**: aplikacja od 0.9.166 pokazuje bieg DCT z proporcji
  RPM/prędkość (metoda jak GIpro DS). Stałe biegów zmierzone z 3460 próbek
  jazdy (hamowanie/stała, sprzęgło wpięte): **1.≈91,0; 2.≈68,7; 3.≈52,5;
  4.≈44,2; 5.≈38,7; 6.≈35,2** [obr/min na km/h]. 1. bieg startuje przez
  **poślizg sprzęgła** — stosunek zależy od obrotów i potrafi być zawyżony
  do ~120-200 (log 14:17); dlatego wszystko powyżej ~80 liczone jest jako
  1. bieg (inaczej wskaźnik migał 1↔N zależnie od obrotów — zgłoszone 26.12).
  Próbki między klastrami (zmiana biegu, duży poślizg) → **trzymany ostatni
  bieg**; N tylko na postoju (prędkość < 5 km/h).
  W pliku .hvfr bieg zapisany jest w kodach bajtów VFR800F (01/03/06/05/02/04,
  N=07) — przelicznik w `GearPos`.

### 8.2. Pozostałe tabele MGH w ruchu (log 10:21–10:23)

- **0xD1**: bajt[4] = **1 gdy silnik pracuje / 0 gdy off** (✅ zgodne z VFR800F);
  bajt[2] = 0x00 przy DCT w P — kalibracja biegów dopiero w jeździe.
- **0xD0**: **żywa** — zmieniają się bajt[0] (0x82/0x01), [11–12] (u16 347–364)
  i [19]; zawartość do zdekodowania.
- **0x21 / 0x71**: **0x21 jest żywa** — na ciepłym jałowym `0E 80 01 1A 80 01`
  (sonda 1: 0,27 V, sonda 2: 0,51 V — pętla closed-loop pracuje; na zimno
  `FF 80 00 FF 80 00`). Format: 2 sondy × 3 B (o2_v, stft, heater) — aplikacja
  od 0.9.165 czyta obie strony z tabeli 0x21. **0x71** = zamrożona kopia
  (freeze frame, jak 0x66 dla 0x16) — do potwierdzenia.

**DTC dla MGHHA07:** publicznie dostępne źródła nie dokumentują identyfikatorów
komend odczytu/kasowania DTC dla tej rodziny (MCU Innovations potwierdza tylko
*że* funkcje są obsługiwane komercyjnie). Aplikacja **nie zgaduje** komend:
odczyt DTC korzysta z konwencji PEP/SPC (tabela 0x00, bajt 5 = liczba kodów) —
dla MGH zwraca więc 0 kodów i **status DTC dla tego ECU jest niezweryfikowany**,
dopóki nie potwierdzimy formatu na realnym motocyklu.

**Źródła zewnętrzne (zgodne z pomiarami):**
- AutotronicCommunity, *Honda Keihin KLine Protocol* (GitHub) — wake/init,
  checksum `100 − (Σ AND FF)`, przykłady ramek; capture „ECU HONDA K25 901"
  pokazuje pary tabel 0x17↔0x67 i 0x21↔0x71 oraz 0xD0 (21 B) / 0xD1 (6 B).
- MCU Innovations — VFR1200X CROSSTOURER (2012–2018): protokół *Honda Keihin
  KLINE PGMFI*, ECU Keihin **SH7058**, lista numerów 38770-MGH-* z calid.

---

## 7. Tabela 0x00 — identyfikacja ECU (10 B) ✅

Przykład (VFR800F RC79): `01 01 7A 01 03 00 00 00 00 00`
- bajty 0–4 = `01 01 7A 01 03` — identyfikator wersji oprogramowania ECU („soft 01017A”),
- bajty 5–6 = liczba kodów DTC zapisanych w ECU + pierwsze kody (patrz `readDtcs` w aplikacji),
- pozostałe = 0.

---

## 8. Tabele 0x11 / 0x13 / 0x17 — puste na RC79 ◐

Na innych Hondach (HondaECU) to główne tabele live (0x11 = 20 B z IACV, 0x13 = 14 B,
0x17 = 19 B). **RC79 odpowiada na nie pustym payloadem** (`02 05 71 TT CS`) — ECU tej
wersji eksponuje dane live wyłącznie przez 0x10. Układy bajtów dla tych tabel (gdyby
inny model ich potrzebował) są w `core/protocol/decode.py` / `core/Decode.kt`.

---

## 9. Metodologia odkrywania pól (jak szukać kolejnych)

1. **Pełny skan 0x00–0xFF** (aplikacja: menu ⋮ → „Skaner tabel…” / zakładka „Skaner tabel”)
   w ustalonym stanie motocykla; raport (JSON/TXT) + etykieta stanu; wysyłka na serwer.
2. Powtórzyć skan dla każdego stanu A/B (np. bieg N vs 1…6, sprzęgło out/in, paliwo pełne vs niskie, stojan z/albo bez podnóżka).
3. **Diff bajt po bajcie**: szukamy bajtów, które zmieniają się **dokładnie** wraz ze stanem
   (bieg: 7 stabilnych wartości; paliwo: monotonicznie z poziomem), a nie z obrotami/temperaturą.
4. Kontrola fałszywych trafień: powtórka stanu (N vs N2) musi być identyczna; ramki z błędną
   sumą kontrolną nie są danymi (przekłamania 1 bitu na K-Line imitowały „tabele” 0x14/0x90).
5. Znaleziony bajt → dekoder + walidacja na jeździe (log `[GEAR]`: obroty/prędkość/bajt).

**Otwarte pytania / TODO:**
- [ ] poziom paliwa — brak zmiany w dotychczasowych zrzutach (pełny bak); powtórzyć A/B przy niskim stanie,
- [ ] 0x20 bajt 1–2 (STFT/heater?), 0x60, 0x70, 0xD0 (bajty 12–13 u16) — rozkodować,
- [ ] 0xD1 bajt 0 — 0x80 przy silniku off: stan zapłonu czy inna flaga?

---

## 10. Licencja i wykorzystanie

Dokumentacja powstaje w projekcie **Honda Diagnostic Tool** (GPL-3.0-or-later).
Wykorzystanie w kodzie: `core/protocol/decode.py` + `core/Decode.kt` (tabela 0x10),
`core/GearPos.kt` + `HondaEcu.readGearPayload()` (0xD1).
Referencje: HondaECU (GPL-3.0), Honda Data Tables (gonzos.net). Wszystkie pomiary
na własnym egzemplarzu VFR800F RC79.
