/*
 * Honda K-Line Bluetooth interfejs — ESP32 (SPP) <-> K-line 10400 bps 8N1
 *
 * ESP32 zastępuje FT232RL: strona Bluetooth (SPP, nazwa "Honda-KKL") po jednej
 * stronie, strona K-line (driver z płytki KKL lub własny tranzystorowy) po drugiej.
 *
 * PROTKOŁ po stronie Bluetooth (aplikacja <-> ESP32):
 *   - strumień bajtów 1:1 z K-line (transparent),
 *   - 0xF0 to znak ucieczki (ESC):
 *       F0 70  -> wykonaj impuls wake: K-line LOW 70 ms, potem HIGH 130 ms,
 *                 odpowiedź: F0 71 (potwierdzenie wykonania breaka),
 *       F0 F0  -> dosłowny bajt 0xF0 (dane),
 *       F0 X   -> dosłowny bajt X (na przyszłość).
 *   - Dane w kierunku ECU->aplikacja również są escapowane (0xF0 jako F0 F0),
 *     więc aplikacja zawsze rozdziela dane od komend.
 *
 * Sprzęt (wariant z płytką KKL "BF-90"):
 *   GPIO17 (TX) -> TX node drivera K-line (tam gdzie było FT232 TXD; 3,3 V — tak samo)
 *   GPIO16 (RX) <- RX node (wyjście LM321) przez DZIELNIK 10k/20k (ESP32 nie jest 5V-tolerant!)
 *   VIN 5 V z przetwornicy 12->5 V (zasilana z +12 V DLC), wspólna masa.
 *   FT232RL: odlutować/przetnąć nóżki TXD i RXD (nie wolno łączyć dwóch wyjść w jedno).
 *
 * UWAGA: to musi być klasyczny ESP32 (WROOM-32 / WROVER). ESP32-C3/S3/C6/H2 mają
 * tylko BLE i NIE obsługują SPP — nie zadziałają z aplikacją.
 * Na WROVER (PSRAM) GPIO16/17 są zajęte — użyj GPIO25 (TX) i GPIO26 (RX).
 */

#include <BluetoothSerial.h>

static const uint32_t KLINE_BAUD = 10400;
static const int PIN_KTX = 17;   // -> TX node drivera K-line
static const int PIN_KRX = 16;   // <- RX node (przez dzielnik 10k/20k)

static const uint8_t ESC       = 0xF0;
static const uint8_t CMD_BREAK = 0x70;
static const uint8_t ACK_BREAK = 0x71;

BluetoothSerial SerialBT;
HardwareSerial KLine(1);   // UART0 zostaje dla USB (debug)

static void klineBegin() {
  KLine.begin(KLINE_BAUD, SERIAL_8N1, PIN_KRX, PIN_KTX);
}

/* Impuls budzenia Hondy: 70 ms LOW + 130 ms HIGH na K-line.
 * Odpinamy UART od pinu TX, sterujemy pinem jako GPIO, po impulsie przywracamy UART. */
static void klineBreak() {
  KLine.flush();                    // dokończ oczekujące nadawanie
  KLine.end();                      // zwolnij piny
  pinMode(PIN_KTX, OUTPUT);
  digitalWrite(PIN_KTX, LOW);       // driver ściąga K-line w dół
  delay(70);
  digitalWrite(PIN_KTX, HIGH);      // powrót do idle (K-line ~12 V przez pull-up)
  delay(130);
  klineBegin();
}

/* Czeka na bajt z Bluetooth; false = timeout (ms). */
static bool readBt(uint8_t &out, uint32_t timeoutMs) {
  uint32_t t0 = millis();
  while (!SerialBT.available()) {
    if (millis() - t0 > timeoutMs) return false;
    delay(1);
  }
  out = (uint8_t)SerialBT.read();
  return true;
}

void setup() {
  Serial.begin(115200);             // debug przez USB (opcjonalnie)
  Serial.println("KKL-BT start");
  klineBegin();
  SerialBT.begin("Honda-KKL");      // slave SPP; PIN parowania domyślnie 1234/0000
}

void loop() {
  // ---- Bluetooth -> K-line (z escapowaniem komend) ----
  while (SerialBT.available()) {
    uint8_t b = (uint8_t)SerialBT.read();
    if (b == ESC) {
      uint8_t c;
      if (readBt(c, 50)) {
        if (c == CMD_BREAK) {
          klineBreak();
          SerialBT.write(ESC);        // potwierdzenie: F0 71
          SerialBT.write(ACK_BREAK);
          Serial.println("BREAK ok");
        } else if (c == ESC) {
          KLine.write(ESC);           // dosłowne F0
        } else {
          KLine.write(c);             // dosłowny bajt (kompatybilność na przyszłość)
        }
      } else {
        KLine.write(ESC);             // samotny ESC — przekaż jako dane
      }
    } else {
      KLine.write(b);
    }
  }

  // ---- K-line -> Bluetooth (escapujemy 0xF0) ----
  while (KLine.available()) {
    uint8_t b = (uint8_t)KLine.read();
    if (b == ESC) SerialBT.write(ESC);
    SerialBT.write(b);
  }

  // ---- Bluetooth rozłączony: wyczyść śmieci z K-line ----
  if (!SerialBT.connected()) {
    while (KLine.available()) KLine.read();
  }
}
