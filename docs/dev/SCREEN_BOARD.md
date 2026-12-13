# The TFT screen board (Wi-Fi) and how to test it without the hardware

The gate shows its answer in two places: the **computer window** (always) and, when a screen board is set up, a
**2.0 inch TFT** next to the gate for the driver. The screen is a convenience. It never decides anything and the gate
works without it.

```
 gate laptop (gate_desk.py) ──Wi-Fi, through your own router──► screen board (ESP32-S3 + TFT)
        POST http://<board address>/show     header X-Device-Key
        {"mode","direction","hint","result","ok"}                 the board draws it
 screen board ──every 10 s──► backend POST /api/device/heartbeat  (the Gate tab shows "gate-screen" Online/Offline)
```

## Parts and wiring
- ESP32-S3 board, 2.0 inch 240x320 SPI TFT (model LA064, pins GND VCC DC CS CLK SDA RES BLK). The driver chip is
  assumed to be an ST7789 (not confirmed from the photos).
- Wiring (from the existing `gate_display.ino`): BLK->IO42, RES->RST, SDA->IO40, CLK->IO41, CS->IO47, DC->IO39, VCC->3V3, GND->GND.
- Sketch: `esp32/gate_display_wifi/gate_display_wifi.ino`. Libraries: Adafruit GFX, Adafruit ST7789, ArduinoJson 7.
- **It was written without the board and has not been compiled or run.** Expect to fix small things on the first flash.

## Setup (once the board is available)
1. Fill in `WIFI_SSID`, `WIFI_PASS`, `BACKEND_URL`, `DEVICE_KEY` at the top of the sketch (your own router, not the school Wi-Fi).
2. Flash it. The screen and the Serial Monitor (115200) show the board's address.
3. In the router, reserve that address for the board (DHCP reservation, "same IP"), so it never changes.
4. Put the address in `deploy\run-gate-desk.bat` as `DISPLAY_URL` (for example `http://192.168.0.160`).
5. Start the gate desk. The first message sent is the hint for the picked lane.

## What the screen shows
Mode (CAMERA or RFID), the lane (IN or OUT), the hint ("Point the plate at the camera" / "Tap the RFID card on the reader"),
and after each answer **OPEN <plate>: <message>** in green or **KEEP CLOSED ...** in red. A few seconds after an answer
the hint comes back. One screen shows the lane that last had an event.

## If the board is off or unreachable
Sending runs in a background thread with a 1 second timeout. The gate keeps working, the computer window still shows the
answer, and the desk prints one warning ("Display ... is not reachable"), and one note when it is back. If updates pile
up while the board is slow, only the newest is sent.

## Testing without the ESP32 and the TFT (do this first)
`tools/fake_display.py` pretends to be the board. It checks the key, prints every update and draws what the TFT would show
(320x240) into `fake_display_screen.png`, which you can open to check the layout.

```
set DEVICE_API_KEY=GateKey2026Mabini
python tools\fake_display.py                       (leave this window open)
python tools\gate_desk.py --backend http://localhost:8080 --camera-in 1 --camera-out 2 --display-url http://localhost:8099
```
Then read a plate or tap a card. The fake window prints `SCREEN CAMERA IN | ... | OK OPEN ABC 1234: Welcome` and the
picture updates. Useful checks:
- Close the fake window while the desk runs: the desk prints one warning and keeps working.
- `python tools\fake_display.py --delay 2.5` (a slow board): the desk does not slow down.
- Wrong `DEVICE_API_KEY` in the fake window: the desk warns and the gate still works.

Automatic tests (no hardware, no camera): `python tools\test_display_link.py` (6 tests, they start the fake board themselves).

The board's side can be tried from a browser or `curl` once it is on the network:
`curl -X POST http://<address>/show -H "X-Device-Key: <key>" -H "Content-Type: application/json" -d "{\"mode\":\"CAMERA\",\"direction\":\"IN\",\"hint\":\"test\",\"result\":\"OPEN TEST: Welcome\",\"ok\":true}"`
and `http://<address>/` in a browser answers "gate-screen is running".

## Security notes
- The board only accepts `/show` with the correct `X-Device-Key`, and the message size is limited by the sketch (texts cut to 60 characters).
- The key is typed into the sketch, so do not publish the sketch with the real key. Use the same key as `DEVICE_API_KEY`.
- The plate and the message are shown on a screen at the gate: the screen shows what the driver already knows, not names or school IDs.
