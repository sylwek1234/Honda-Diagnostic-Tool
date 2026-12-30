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
| K (bus) | K-Line motocykla (złącze Honda 4P: pin 1 — przez adapter na OBD-II pin 7) |

## Wariant Wi-Fi (zalecany)

	ools/esp32_kline_bridge_wifi/esp32_kline_bridge_wifi.ino — mostek
 otwiera AP **„HONDA-KLINE”** (otwarty, IP 192.168.4.1) i serwer TCP na
 porcie **35000**; przelot bajt↔bajt na Serial2 (10400 8N1, GPIO16/17).
 Telefon dołącza do AP raz w ustawieniach systemowych, a aplikacja
 łączy się sama (menu ⋮ → „Połącz przez Wi-Fi”). Zaleta: brak parowania
 i brak uprawnienia BLUETOOTH_CONNECT; wada: w trakcie sesji telefon
 nie ma internetu (wysyłka logów/sesji po rozłączeniu). Ostatnio
 używany transport (Wi-Fi/BT) jest zapamiętywany — aplikacja łączy się
 przy starcie przez niego i go ponawia aż do odpowiedzi ECU.
  Przy pierwszym użyciu „Połącz przez Wi-Fi” otwiera wybór sieci
  (ustawienia Wi-Fi) i po powrocie zapamiętuje SSID mostka — kolejne
  kliknięcia łączą się bezpośrednio.
 Odbiór rozmowy / wygaszony ekran nie przerywają sesji (foreground
 service LiveLinkService z powiadomieniem i wakelockiem).

## Aplikacja

menu ⋮ → **„Połącz przez Bluetooth"** → wybór sparowanego urządzenia
(wymagane uprawnienie BLUETOOTH_CONNECT na Androidzie 12+) → połączenie
działa jak po kablu: wake/init, profile ECU (auto po calid), live, skaner.

## Schemat

![Schemat połączeń mostka ESP32 + L9637D](img/esp32_l9637d_bridge.png)

(Wersja wektorowa do druku: [`img/esp32_l9637d_bridge.svg`](img/esp32_l9637d_bridge.svg))
Kluczowe punkty: wspólna masa wszystkich elementów, VCC (3) z 3,3 V ESP32
(nie 5 V), bezpiecznik 0,5 A + TVS na +12 V, LI (8) → VS, LO (2) niepodłączone.

## Zasilanie mostka

Wariant zalecany dla montażu na stałe: **+12 V i masa z DLC + przetwornica
buck 12 V→5 V podpięta do gniazda USB ESP32** (żadnego powerbanku).

- **Nigdy nie zasilać z linii K-Line** (DLC pin 4 / O-W) — to linia danych;
  w spoczynku leży na ~12 V (podciągnięta w ECU), więc multimetrem wygląda
  jak zasilanie, ale nie daje prądu — obciążenie jej unieruchamia
  komunikację i może uszkodzić nadajnik w ECU.
- Właściwe piny DLC znajdź multimetrem: masa = ciągłość z minusem
  akumulatora; +12 V = trzyma 12 V **pod małym obciążeniem** (żaróweczka /
  rezystor 470 Ω) — K-Line pod obciążeniem wyraźnie spada. Sprawdź też,
  czy 12 V jest po zapłonie, czy stałe.
- **Zasilanie stałe = ryzyko rozładowania** akumulatora (ESP32 pobiera
  ciągle ~30–50 mA; mały akumulator motocyklowy padnie po 1–2 tygodniach
  postoju) — preferuj źródło przełączane zapłonem albo dodaj przełącznik.
- Przetwornica: wejście odporne do ≥40 V (load dump; LM2596/mini-560),
  wyjście 5 V/1 A wystarczy (szczyty ESP32+BT ~150 mA); na wejściu
  **bezpiecznik 0,5 A** i TVS (np. SMBJ33A); na wyjściu kondensator
  470–1000 µF pomaga przetrwać spadki przy rozruchu (ESP32 może wtedy
  zrestartować się — aplikacja i tak połączy się ponownie).
  Moduł LM2596S jest **regulowany**: potencjometrem ustaw **5,00 V
  multimetrem ZANIM podłączysz ESP32** (moduł przychodzi z losowym
  ustawieniem — za wysokie napięcie uszkadza AMS1117/CP2102), a po
  ustawieniu **zablokuj potencjometr** (kropka lakieru/klej na gorąco —
  wibracje potrafią go przekręcić).
- **Masa wspólna**: minus DLC = minus przetwornicy = GND ESP32 = masa
  motocykla. Nie zasilać jednocześnie z dwóch źródeł (przetwornica +
  powerbank).
- L9637D bez zmian: **VS** → +12 V zapłonu (może być pin DLC +12 V),
  **VCC** → 3,3 V z ESP32, **K** → DLC pin 4.

### Adapter DLC → OBD-II (zastosowany montaż)

Mostek jest montowany przez adapter złącza **Honda 4P → OBD-II**
(numeracja pinów jak na wtyczce Hondy: 1–2 górny rząd, 3–4 dolny rząd):

| Pin złącza Honda 4P | Sygnał | OBD-II pin |
|---|---|---|
| 1 (górny rząd, lewy) | K-Line | 7 |
| 2 (górny rząd, prawy) | GND | 4 + 5 |
| 3 (dolny rząd, lewy) | VBAT / +12 V | 16 |
| 4 (dolny rząd, prawy) | GND | 4 + 5 |

Okablowanie mostka (na pinach złącza Honda 4P / zaciskach adaptera):

```
1 (K-Line)  ──► L9637D K
2/4 (GND)   ──► L9637D GND + GND ESP32 + IN− przetwornicy (masa wspólna)
3 (VBAT)    ──► [bezpiecznik 0,5 A + TVS] ──► L9637D VS + IN+ przetwornicy
przetwornica OUT (5 V, USB) ──► gniazdo USB ESP32
```

Do sprawdzenia przy montażu: czy OBD-II pin 16 (DLC +12 V) jest po zapłonie,
czy stały (ryzyko rozładowania przy stałym) i czy K-Line (pin 7) leży na
~12 V przy zapłonie ON (potwierdzenie ciągłości toru danych).

## Ograniczenia / uwagi

- **VLinker MC+ / ELM327**: adaptery rodziny ELM przepuszczają tylko
  komendy OBD — nie potrafią przesłać surowych ramek Hondy (niestandardowe
  wybudzenie i suma kontrolna). Do tego protokołu potrzebny jest most
  na transceiverze (L9637D) albo FTDI.
- Nie zaleca się jednoczesnego USB i BT (transport wybiera połączenie).
