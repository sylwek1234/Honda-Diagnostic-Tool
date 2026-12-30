// ESP32 K-Line Wi-Fi bridge: transparent TCP <-> Serial2 pass-through.
//
// The phone joins the open access point "HONDA-KLINE" (softAP gateway
// 192.168.4.1) and opens a TCP connection to 192.168.4.1:35000. Every byte
// from the phone goes to the L9637D transceiver over Serial2 (10400 8N1)
// and every byte coming back from the K-Line goes to the phone. No protocol
// logic here — the app speaks the same Honda K-Line protocol as over a cable.
//
// Wiring (identical to the Bluetooth variant):
//   L9637D K  -> DLC pin 1 (K-Line, via the DLC->OBD2 adapter -> OBD pin 7)
//   L9637D VS -> +12 V (DLC pin 3 / OBD pin 16, ignition)
//   L9637D GND-> common ground with the ESP32 and the bike
//   L9637D TXD-> GPIO17 (TX2), RXD -> GPIO16 (RX2), VCC -> 3.3 V from ESP32
//
// Arduino IDE / arduino-cli: board "ESP32 Dev Module", Serial2 on 16/17.
#include <WiFi.h>

const char* AP_SSID = "HONDA-KLINE";
const uint16_t TCP_PORT = 35000;
const int8_t RXD2 = 16;   // ESP32 RX2 <- L9637D TXD
const int8_t TXD2 = 17;   // ESP32 TX2 -> L9637D RXD
const uint32_t BAUD = 10400;

WiFiServer server(TCP_PORT);
WiFiClient client;

void setup() {
  Serial.begin(115200);                            // debug only
  Serial2.begin(BAUD, SERIAL_8N1, RXD2, TXD2);
  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID);                            // open AP, IP 192.168.4.1
  server.begin();
  server.setNoDelay(true);
  Serial.print("AP ");
  Serial.print(AP_SSID);
  Serial.print(" IP ");
  Serial.println(WiFi.softAPIP());
}

void loop() {
  // keep at most one client (the app); a dead client is dropped
  if (client && !client.connected()) {
    client.stop();
  }
  if (!client) {
    client = server.accept();
    if (client) {
      client.setNoDelay(true);
      Serial.println("client connected");
    }
  }

  // phone -> K-Line (wake = 80x 0x00 goes out as one burst)
  if (client && client.available()) {
    uint8_t buf[256];
    int len = 0;
    while (client.available() && len < (int)sizeof(buf)) {
      buf[len++] = (uint8_t)client.read();
    }
    Serial2.write(buf, len);
  }

  // K-Line -> phone (coalesce briefly so a frame is one TCP write,
  // not one packet per byte at 10400 baud)
  if (Serial2.available()) {
    uint8_t buf[256];
    int len = 0;
    while (Serial2.available() && len < (int)sizeof(buf)) {
      buf[len++] = (uint8_t)Serial2.read();
    }
    delay(2);   // let the rest of the frame arrive
    while (Serial2.available() && len < (int)sizeof(buf)) {
      buf[len++] = (uint8_t)Serial2.read();
    }
    if (client && client.connected()) {
      client.write(buf, len);
    }
  }

  delay(1);
}
