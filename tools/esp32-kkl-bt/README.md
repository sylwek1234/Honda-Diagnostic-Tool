# Interfejs K-Line → Bluetooth na ESP32 (zamiast FT232RL/USB)

Firmware dla płytki **ESP32** (WROOM-32), która zastępuje połączenie USB telefon↔KKL:
telefon łączy się przez **Bluetooth Classic SPP** (`Honda-KKL`), a ESP32 steruje
driverem K-line z płytki KKL „BF‑90" (tranzystory Q1–Q7 + LM321 — używane 1:1).

## Części

| Element | Uwagi |
|---|---|
| ESP32 **DevKit (WROOM-32)** | MUSI być klasyczny ESP32 — **C3/S3/C6/H2 mają tylko BLE, bez SPP → nie działają** |
| Przetwornica step-down 12 V → 5 V | LM2596 / MP1584, min. 1 A |
| Rezystory: 10 kΩ + 20 kΩ | dzielnik na wejście RX (ESP32 NIE jest 5 V-tolerant) |
| Płytka KKL „BF‑90" | driver K-line używany 1:1; FT232RL wyłączamy z obwodu |
| Kable + lutowanie | — |

## Połączenia

| ESP32 | Gdzie | Uwagi |
|---|---|---|
| VIN (5 V) | wyjście przetwornicy 5 V | przetwornica: IN = +12 V i GND z DLC |
| GND | wspólna masa | przetwornica, płytka KKL, DLC — wszystko razem |
| **GPIO17 (TX)** | **TX node** drivera K-line | tam, gdzie był FT232 TXD; poziom 3,3 V — identycznie jak FT232 |
| **GPIO16 (RX)** | wyjście **LM321** (RX node) **przez dzielnik 10k/20k** | 5 V → ~3,3 V; bez dzielnika uszkodzisz GPIO! |
| EN | (opcjonalnie przycisk reset) | niepotrzebny do pracy |

Na płytce KKL: **odlutuj (lub przetnij ścieżki) nóżki TXD i RXD FT232RL** — do
drivera i z LM321 nie wolno mieć jednocześnie dwóch nadajników.
Zasilanie płytki KKL: 5 V z przetwornicy do szyny 5 V (wygodnie: pin VBUS gniazda
USB — płytka „myśli", że jest podpięta do telefonu).

Uwaga do ESP32: na płytce **WROVER** (z PSRAM) GPIO16/17 są zajęte — użyj
GPIO25 (TX) i GPIO26 (RX) i zmień `PIN_KTX`/`PIN_KRX` w firmware.

Jeśli nie chcesz bawić się w śledzenie ścieżek na płytce KKL — zbuduj własny
klasyczny driver K-line: GPIO17 → 1 kΩ → baza NPN (BC547/2N2222), kolektor →
K-line, emiter → GND; K-line pull‑up 510 Ω do +12 V (albo korzysta z pull‑upu w
ECU); RX: K-line → dzielnik 10k/20k → GPIO16, masa wspólna.

## Wgrywanie firmware

1. Arduino IDE → Boards Manager → zainstaluj **„esp32" by Espressif Systems**.
2. Płytka: **ESP32 Dev Module**, port: CP210x (kabel USB do ESP32).
3. Otwórz `esp32_kkl_bt/esp32_kkl_bt.ino`, Upload.
4. **Podczas wgrywania odłącz przetwornicę 5 V** (zasilanie tylko z USB).

## Protokół po stronie Bluetooth

Strumień bajtów 1:1 z K-line + znak ucieczki `0xF0`:

- `F0 70` → wykonaj impuls wake (K-line LOW 70 ms, HIGH 130 ms); odpowiedź `F0 71`
- `F0 F0` → dosłowny bajt `0xF0` (dane)
- `F0 X` → dosłowny bajt X

Dane z ECU też są escapowane (`0xF0` przychodzi jako `F0 F0`), więc aplikacja
zawsze rozdziela dane od komend. HC‑06 tego nie potrafi (SPP nie ma BREAK) —
dlatego break generuje ESP32.

## Szybki test sprzętu (bez aplikacji)

1. Zasil układ z +12 V DLC, zapłon ON.
2. Telefon: sparuj `Honda-KKL` (PIN 1234/0000), otwórz aplikację
   **„Serial Bluetooth Terminal"**, połącz się.
3. Wyślij HEX: `F0 70` → urządzenie odpowie `F0 71`, a na K-line widać
   (scopes/luźny pomiar) impuls 70 ms w dół.
4. Dalej: transport Bluetooth w aplikacji Honda Diagnostic Tool (Android 0.9.98+).

HC‑06 (ZS‑040) zostaje jako zapas — pasuje do wariantu „HC‑06 + Arduino".
