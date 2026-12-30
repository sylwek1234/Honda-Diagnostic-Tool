# Mostek Bluetooth: ESP32 + L9637D (K-Line)

Telefon łączy się przez **Bluetooth Classic SPP** (nazwa `HONDA-KLINE`) z
ESP32, a ESP32 przesyła każdy bajt do transceivera **L9637D** i z powrotem
na K-Line (10400 bps, 8N1). Most jest przezroczysty — aplikacja mówi tym
samym protokołem co po kablu KKL (wybudzenie „80×0x00" przechodzi bez zmian).

## Firmware

`tools/esp32_kline_bridge/esp32_kline_bridge.ino` (Arduino IDE, biblioteka
`BluetoothSerial` jest wbudowana w ESP32). Most przelotowy — brak logiki
protokołu w ESP32.

## Podłączenie L9637D

| L9637D | Podłącz do |
|---|---|
| VS | +12 V (zapłon/przystawka) |
| GND | masa wspólna z ESP32 |
| TXD | GPIO17 (TX2 ESP32) |
| RXD | GPIO16 (RX2 ESP32) |
| K (bus) | K-Line motocykla (DLC Honda: pin 4 / O-W) |

## Aplikacja

menu ⋮ → **„Połącz przez Bluetooth"** → wybór sparowanego urządzenia
(wymagane uprawnienie BLUETOOTH_CONNECT na Androidzie 12+) → połączenie
działa jak po kablu: wake/init, profile ECU (auto po calid), live, skaner.

## Ograniczenia / uwagi

- **VLinker MC+ / ELM327**: adaptery rodziny ELM przepuszczają tylko
  komendy OBD — nie potrafią przesłać surowych ramek Hondy (niestandardowe
  wybudzenie i suma kontrolna). Do tego protokołu potrzebny jest most
  na transceiverze (L9637D) albo FTDI.
- Nie zaleca się jednoczesnego USB i BT (transport wybiera połączenie).
