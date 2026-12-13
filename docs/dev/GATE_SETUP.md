# Gate setup, step by step

> **Optional.** The gate currently uses the laptop camera and the USB RFID reader (`tools/gate_desk.py`, see `docs/dev/HARDWARE.md`). This guide is only for the alternative with ESP32-S3 camera boards.

Everything needed to get the ESP32-S3 camera boards, the plate reader and the backend working together. Do the parts in order. The other guides go deeper: `ESP32_SETUP.md` (the board), `PYTHON_SETUP.md` (Python and the OCR libraries) and `HARDWARE.md` (the device API and the wiring table).

## What connects to what

```
ESP32-S3 camera + RFID (IN)  ─┐   picture + tag, over Wi-Fi
                              ├─► gate laptop: tools/plate_gate.py (reads the plate) ──► backend
ESP32-S3 camera + RFID (OUT) ─┘                                                            │
        │                                                                                   │
        └──────────────────── answer: open or closed ◄─────────────────────────────────────┘
   servo barrier (IN board), LEDs, buzzer
```

The backend never talks to a camera. It only receives the plate as text and the tag number. The gate laptop reads the plate from the board's picture and asks the backend. Each board shows the answer and moves the barrier. An entry needs the plate **and** the RFID tag to belong to the same vehicle (`HARDWARE.md`, section 2).

## Part 1: Choose the device key (and a reader token)

The device key is a secret that the backend and the gate laptop both know. Pick any long text, for example `my-demo-key-2026-gate`. Write it down, you need it in two places. It is **not** stored in the boards.

The reader token is an optional second secret shared by the gate laptop and the boards, so nobody else on the Wi-Fi can send pictures. Pick another long text, for example `my-reader-token-2026`.

## Part 2: Start the backend with the key

In IntelliJ: Run > Edit Configurations, open the Spring Boot run configuration, and add this to the environment variables, next to the ones already there:

```
DEVICE_API_KEY=my-demo-key-2026-gate
```

Run the backend on the server computer. Find the gate laptop's address (the computer that will run `plate_gate.py`; it can be the same computer): open PowerShell there, type `ipconfig`, and note the IPv4 Address (for example `192.168.1.20`). The boards use this address. Windows may ask to allow Java or Python on private networks the first time, so allow it.

## Part 3: Set up the Arduino IDE (once)

The Arduino IDE is only the program that flashes the boards.

1. Install the Arduino IDE (version 2) from arduino.cc.
2. Tools > Board > Boards Manager. Search `esp32` and install the one by Espressif Systems (version 3.x).
3. Sketch > Include Library > Manage Libraries. Install `ArduinoJson` (by Benoit Blanchon, version 7), `ESP32Servo` and `MFRC522`.

## Part 4: Wire each board

Pins are up to you. Whatever GPIO pin you plug a wire into, you write that number in the sketch (Part 5). The full table with suggested pins is in `HARDWARE.md`, section 8.

| Part | Wiring |
|---|---|
| RFID reader (RC522) | `SDA`, `SCK`, `MOSI`, `MISO`, `RST` to five GPIO pins, `3.3V` and `GND`. Never 5V. |
| Servo (the barrier), entrance board only | signal wire to a GPIO pin, red to 5V, brown or black to GND |
| Green LED | GPIO pin, then a resistor of about 220 ohms, then the LED, then GND |
| Red LED | the same, on another pin |
| Buzzer (optional) | GPIO pin and GND |
| Vehicle sensor (optional) | signal to a GPIO pin, `VCC`, `GND` |

- The camera is on the board. Do not use the pins the camera uses.
- Connect the servo's ground to the board's ground.
- If the board restarts whenever the servo moves, give the servo its own 5V supply (with the grounds still joined).
- On the ESP32-S3, avoid pins 0, 19, 20, 45 and 46 (boot and USB).

## Part 5: Fill in and upload the sketch

1. File > Open, choose `esp32/gate_controller/gate_controller.ino`.
2. Tools > Board > esp32, then your exact board (for example ESP32S3 Dev Module), and set PSRAM as your board needs. Plug it in and choose it under Tools > Port.
3. Edit the lines near the top, in the block "CHANGE THESE":

   | Line | What to put |
   |---|---|
   | `DIRECTION`, `DEVICE_ID` | `"IN"` and `"gate-entry"` on the entrance board, `"OUT"` and `"gate-exit"` on the exit board |
   | `WIFI_SSID`, `WIFI_PASS` | your Wi-Fi name and password. The ESP32 works only on 2.4 GHz, not 5 GHz. A phone hotspot is fine if it is set to 2.4 GHz. |
   | `LAPTOP_HOST`, `LAPTOP_PORT` | the gate laptop's address from Part 2, and `8090`. Never `localhost`. |
   | `READER_TOKEN` | the reader token from Part 1, or `""` for none |
   | `RFID_*`, `SERVO_PIN`, `LED_GREEN`, `LED_RED`, `BUZZER`, `IR_PIN` | the GPIO numbers you wired. `-1` means not connected. |
   | `CAM_PIN_*` | leave as they are if your board is the Freenove ESP32-S3-WROOM CAM. Otherwise copy your board's camera pin table. |

4. Press the Upload arrow. If it cannot connect, hold the board's BOOT button while it says "Connecting...".
5. Test the board alone: Tools > Serial Monitor at 115200 baud. It prints `Camera ready.` and its address. Open `http://<board address>/capture` in a browser to see the camera's picture. Tap a tag: `TAG 04A3B2C1` is printed.
6. Do the same for the second board with its own `DIRECTION` and `DEVICE_ID`.

## Part 6: Python (once, on the gate laptop)

Follow `PYTHON_SETUP.md` to install Python 3.12 and the OCR library (EasyOCR). No camera and no USB cable are needed on the laptop.

## Part 7: Give each vehicle its tag

1. A student, faculty member or staff member registers the vehicle in the web app as usual.
2. The super admin approves the vehicle, then opens the person in the **People** page, goes to the **Vehicle** tab, types the tag number (the text printed after `TAG` in the Serial Monitor) and presses **Save tag**.

A vehicle without a tag cannot enter while both the plate and the tag are required.

## Part 8: Run it (on the gate laptop)

1. The backend is running (Part 2).
2. Set the environment variables, or put them in IntelliJ's run configuration for `tools\plate_gate.py`:
   `DEVICE_API_KEY=my-demo-key-2026-gate` and `READER_TOKEN=my-reader-token-2026`. Without `DEVICE_API_KEY` the script asks for the key.
   The backend address is `http://localhost:8080` by default. If the backend runs on another computer, add `--backend http://192.168.1.20:8080`.
3. Run `python tools\plate_gate.py`. The first time it downloads the OCR model, so wait for "Ready."
4. Hold a registered plate with an active reservation in front of the entrance board's camera and tap its tag. The green LED lights, the board beeps, and the barrier lifts for about 5 seconds.
5. Press Ctrl+C to stop.

## Part 9: The exit

Each board decides the direction by its `DIRECTION`. A vehicle seen by the IN board is sent as an entry, and one seen by the OUT board as an exit. Exits are always allowed, so a vehicle is never trapped inside, and the exit is recorded in the log.

- **One barrier:** the entrance board moves it. The exit board only records the exit and shows the green LED. Security lifts the barrier by hand, or fit a second servo to the exit board by setting `HAS_BARRIER` to `true` there.
- **Two laptops:** not needed. Both boards talk to the same gate laptop. If you want the exit on another laptop, run `plate_gate.py` there too with `--backend http://<server address>:8080`, and give the exit board that laptop's address as `LAPTOP_HOST`.

## Without any hardware

- The Gate page lets the parking manager let a vehicle in or out by hand. It uses the same rules.
- `python tools/fake_gate.py --url http://localhost:8080 --key my-demo-key-2026-gate` pretends to be the hardware. Type a plate and a tag (`ABC1234 04A3B2C1`) and it prints OPEN THE BARRIER or KEEP IT CLOSED.
- `python tools/plate_gate.py --test-image car.jpg --rfid 04A3B2C1 --direction IN` tests the plate reading and the backend together with a photo and no board.
- `python camera_test.py http://<board address>` fetches a picture from a board and reads the plate, to check the aim and the light.

## If something does not work

| What you see | What to check |
|---|---|
| The sketch does not upload | Choose the right board and port. Hold BOOT while it says "Connecting...". Try another USB cable (some are charge-only). |
| `CAMERA FAILED` | The camera pins do not match your board, or PSRAM is off in the Tools menu. |
| The red LED stays on after power-up | The board did not join the Wi-Fi, or the camera failed. Check the name and password, and that it is 2.4 GHz. |
| Serial Monitor shows `REFUSED: Use the manual gate` | The board cannot reach the gate laptop. Check `LAPTOP_HOST` and `LAPTOP_PORT`, that `plate_gate.py` is running, that both are on the same Wi-Fi, and the Windows firewall prompt for Python. Test `http://<laptop address>:8090/health` from a phone. |
| `Wrong reader token` | `READER_TOKEN` in the sketch must equal the laptop's `READER_TOKEN`. |
| The message says `Server refused the request` | `DEVICE_API_KEY` on the laptop must equal the one on the backend. |
| `UNKNOWN_TAG` or `TAG_MISMATCH` | The tag is not assigned to this vehicle. The super admin assigns it (Part 7). |
| The barrier does not move | Check the servo pin number and that it has 5V and a shared ground. Only the entrance board moves a barrier. |
| The Gate page shows no device | Nothing has contacted the backend yet. The board sends its first heartbeat within 10 seconds of joining the Wi-Fi, and the laptop passes it on. |
| The camera reads the wrong plate | More light, the plate closer and straight on, a bigger print. Check the picture at `/capture`. |
| Registered plate, but KEEP CLOSED | The vehicle must be approved, have its tag, and have a reservation that covers right now. The message says which. |
