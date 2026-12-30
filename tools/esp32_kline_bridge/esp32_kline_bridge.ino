#include "BluetoothSerial.h"

// Honda Diagnostic Tool — K-Line bridge: ESP32 + L9637D
//
// Telefon  <->  Bluetooth SPP (nazwa "HONDA-KLINE")  <->  UART2 10400 8N1
//          <->  L9637D  <->  K-Line motocykla.
//
// Most jest PRZEZROCZYSTY: kazdy bajt z BT idzie na UART i odwrotnie.
// Wybudzenie Hondy "80x0x00" przechodzi przez most bez zmian (80 bajtow
// zero = ~77 ms niskiego poziomu K-Line).
//
// Polaczenie L9637D (DIP8 / SO8):
//   VS   -> +12 V (przystawka/zaplon)
//   GND  -> masa
//   TXD  -> GPIO17 (TX2 ESP32)   (wejście sterujące transceivera)
//   RXD  -> GPIO16 (RX2 ESP32)   (wyjście z magistrali)
//   K    -> K-Line motocykla (pin 4 DLC / O/W w zlaczu Hondy)
//
// Uwaga: L9637D zasila sie z +12 V motocykla, masa wspólna z ESP32.

BluetoothSerial bt;
HardwareSerial kline(2);

void setup() {
  Serial.begin(115200);
  kline.begin(10400, SERIAL_8N1, 16, 17);   // RX=16, TX=17
  bt.begin("HONDA-KLINE");
  Serial.println("HONDA-KLINE ready");
}

void loop() {
  while (kline.available()) bt.write(kline.read());
  while (bt.available()) kline.write(bt.read());
}
