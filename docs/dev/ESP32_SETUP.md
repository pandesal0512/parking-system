# ESP32-S3 gate board setup (Arduino IDE, Windows)

> **Optional.** The gate currently uses the laptop camera and the USB RFID reader (`tools/gate_desk.py`, see `docs/dev/HARDWARE.md`). This guide is only for the alternative with ESP32-S3 camera boards.

This guide sets up the ESP32-S3 camera board that reads the RFID tag, photographs the plate and opens the barrier.
It covers installing the Arduino IDE (the tool that flashes the board), the board package and libraries, the sketch
settings, wiring, uploading and testing. You need one board per lane: one for the entrance (IN) and one for the exit (OUT).

## How the parts work together

1. A driver taps an **RFID tag** on the reader. The board takes a **picture of the plate**.
2. The board sends the picture and the tag number over Wi-Fi to the **gate laptop**, which runs `tools/plate_gate.py`.
   The laptop reads the plate from the picture and asks the backend.
3. The backend checks that the plate and the tag belong to the same approved vehicle with a valid reservation.
4. If **allowed**, the board lights the green LED, beeps briefly, and (entrance board only) lifts the barrier (servo)
   for about 5 seconds. If **refused**, or if nothing can be reached, the red LED lights and the barrier stays closed.
5. The board sends a heartbeat every 10 seconds so the dashboard shows it as Online.

The gate laptop, the server computer (the backend) and the boards must all be on the same Wi-Fi network.
The board does not need the device key: only the gate laptop talks to the backend.

## What you need

- An **ESP32-S3 board with a camera** (OV2640), for example the Freenove ESP32-S3-WROOM CAM. One for each lane.
- A USB cable that carries data, not charge-only
- An **RC522 RFID reader** for each board, and a tag for each vehicle
- A servo for the barrier (SG90 or similar) for the entrance board, plus two LEDs (green and red) and resistors
- Optional: a buzzer, and an IR obstacle sensor that tells the board a vehicle is at the gate
- A Wi-Fi network: your router, or a phone hotspot
- The sketch: `esp32\gate_controller\gate_controller.ino`

## 1. Install the Arduino IDE

Download the Arduino IDE (version 2) from arduino.cc and install it. It is only the program used to flash the board. It is a
separate program from IntelliJ, so it has its own menus. Its settings are under **File > Preferences**.

## 2. Install the ESP32 board package

1. Open **Tools > Board > Boards Manager**.
2. Search for `esp32`.
3. Install the package by **Espressif Systems** (version 3.x). The camera library is part of this package.

Do not install the "Arduino ESP32 Boards" package. It's for a different set of boards.

In **File > Preferences**, the **Additional boards manager URLs** box should be empty. The official Espressif package
doesn't need a URL.

## 3. Choose the board and its settings

1. Click the **Select Board** dropdown at the top of the window.
2. Type `ESP32S3` and choose **ESP32S3 Dev Module**.
3. In the **Tools** menu set **PSRAM** to **OPI PSRAM** (or as your board's page says; the camera needs PSRAM for good pictures)
   and **Partition Scheme** to **Huge APP** if the sketch does not fit.

If your board has its own entry in the list, choose that instead.

## 4. Install the libraries

Open the Library Manager (the book icon in the left sidebar) and install:

- **ArduinoJson**, version **7** (the sketch uses version 7 syntax)
- **ESP32Servo**
- **MFRC522** (by GithubCommunity, version 1.4.x)

## 5. Open the sketch

Go to **File > Open** and select `gate_controller.ino` from `esp32\gate_controller`. Arduino IDE expects the file
name to match its folder name, so keep the folder and file names as they are.

## 6. Change the settings at the top of the sketch

| Setting | What to put there |
|---|---|
| `DIRECTION` | `"IN"` on the entrance board, `"OUT"` on the exit board |
| `DEVICE_ID` | `"gate-entry"` on the entrance board, `"gate-exit"` on the exit board |
| `WIFI_SSID` | The Wi-Fi name (or the phone hotspot name) |
| `WIFI_PASS` | The Wi-Fi password |
| `LAPTOP_HOST` | The gate laptop's IPv4 address, for example `192.168.1.20`. Run `ipconfig` on the laptop to find it. Never use `localhost`. |
| `LAPTOP_PORT` | `8090`, or the `--port` you gave `plate_gate.py` |
| `READER_TOKEN` | The same text as the `READER_TOKEN` environment variable on the laptop, or `""` if you do not use one |
| `RFID_*` | The GPIO pins of the RC522 (see the wiring table in `docs/dev/HARDWARE.md`) |
| `SERVO_PIN` | The GPIO pin of the servo signal wire (entrance board) |
| `LED_GREEN`, `LED_RED` | The GPIO pins of the LEDs |
| `BUZZER` | The GPIO pin of the buzzer, or `-1` if there isn't one |
| `IR_PIN` | The pin of a vehicle sensor, or `-1` if there isn't one |
| `CAM_PIN_*` | The camera pins. The defaults are the commonly published Freenove ESP32-S3-WROOM CAM map. **Check them against your board's pin table.** |

The pin numbers in the sketch are placeholders. Check them against your wiring and your board before you flash.

## 7. Wire the parts

- **RC522:** `SDA` to `RFID_SS`, `SCK`, `MOSI`, `MISO`, `RST` to their pins. Power it from **3.3V** (never 5V) and connect its ground.
- **Servo (entrance board):** signal wire to `SERVO_PIN`. Power it from **5V** (not the 3.3V pin), and connect its ground to the board's ground.
- **LEDs:** each LED goes through a resistor (about 220 to 330 ohms) to its pin, and then to ground.
- **Buzzer:** connect it to `BUZZER`, or leave `BUZZER` at `-1`.

Share a common ground between the board and the servo power supply. Without it, the servo can behave erratically.

## 8. Upload

1. Plug the board into the laptop with the USB cable.
2. Go to **Tools > Port** and choose the port that appears (for example `COM5`).
3. Click the **Upload** arrow.
4. If the upload fails at "Connecting...", hold the board's **BOOT** button while the upload starts, then release it.

## 9. Test the board

1. Open **Tools > Serial Monitor** and set the baud rate to **115200** (bottom right).
2. Watch the red LED. It stays on while the board starts and connects to Wi-Fi (up to 20 seconds). When it goes off, the board is ready.
3. The Serial Monitor shows `Camera ready.` and the board's address, for example `192.168.1.50`.
4. Open `http://192.168.1.50/capture` in a browser (add `?token=<READER_TOKEN>` if you set one). You should see what the
   camera sees. Aim it at where the plate will be. A plate needs good light and should fill a good part of the picture.
5. Tap an RFID tag on the reader. The Serial Monitor prints `TAG 04A3B2C1`. That number is what the super admin types into the
   vehicle in the web app.
6. Without the gate laptop running, the board prints `REFUSED: Use the manual gate` and keeps the barrier closed. That is correct.

## 10. Run the plate reader with the boards

Make sure the backend is running. On the gate laptop, in the IntelliJ terminal run:

```
<python-folder>\Scripts\python.exe tools\plate_gate.py
```

It asks for the device key (or reads `DEVICE_API_KEY`) and prints `Ready.` Hold a toy vehicle with its plate in front of
the camera, tap its tag, and the board moves the barrier. The laptop prints one line per read with the plate, the tag
and the result. To try the plate reading alone, use a photo: `python tools\plate_gate.py --test-image car.jpg --rfid 04A3B2C1`.

## Using a phone hotspot

A phone can replace the Wi-Fi router, as long as the boards, the laptop, and the phone's hotspot are all connected.

1. Turn on the hotspot on the phone. On Android: Settings > Network & internet > Hotspot & tethering. On iPhone: Settings > Personal Hotspot.
2. Connect the laptop to the hotspot.
3. Set `WIFI_SSID` and `WIFI_PASS` in the sketch to the hotspot's name and password.
4. The ESP32 needs **2.4 GHz** Wi-Fi. On an iPhone, turn on **Maximize Compatibility**. On Android, choose the 2.4 GHz band if the option is offered.
5. Run `ipconfig` on the gate laptop again, because the hotspot gives it a new IP address. Update `LAPTOP_HOST` in the sketch and upload again.
6. If Windows asks about the new network, allow Python (and Java on the server computer) on it.

Keep the phone plugged in during testing, since hotspots use a lot of battery. Some carriers block hotspot use.

## Troubleshooting

| What you see | Cause | Fix |
|---|---|---|
| Upload fails at "Connecting..." | The board isn't in download mode | Hold **BOOT** while the upload starts, then release it |
| `CAMERA FAILED` in the Serial Monitor | Wrong camera pins, or PSRAM is off | Check the `CAM_PIN_*` map against your board, and set **Tools > PSRAM** |
| Red LED stays on | No Wi-Fi connection, or the camera failed | Check the network name and password, and that it's 2.4 GHz |
| `REFUSED: Use the manual gate` | The board can't reach the gate laptop | Check that `plate_gate.py` is running, `LAPTOP_HOST` and `LAPTOP_PORT` are right, and allow Python through the Windows firewall. Test `http://<laptop address>:8090/health` from a phone |
| `REFUSED: Wrong reader token` | `READER_TOKEN` differs | Make the sketch and the laptop's `READER_TOKEN` exactly equal |
| Refused with `TAG_MISMATCH` or `UNKNOWN_TAG` | The tag is not assigned to this vehicle | The super admin assigns the tag to the vehicle in the web app |
| Barrier doesn't move | Servo wiring or power, or this is the OUT board | Power the servo from 5V, share the ground, check `SERVO_PIN`. Only the entrance board moves a barrier |
| No `TAG ...` line when a tag is tapped | RC522 wiring | Check the RFID pins and that the reader gets 3.3V |
| Board not in the port list | Charge-only USB cable, or a driver problem | Try a different cable. Unplug and replug the board |

## Checklist

- [ ] Arduino IDE installed, with the Espressif esp32 package and the ESP32S3 Dev Module board selected, PSRAM set
- [ ] ArduinoJson (version 7), ESP32Servo and MFRC522 installed
- [ ] `DIRECTION`, `DEVICE_ID`, `WIFI_SSID`, `WIFI_PASS`, `LAPTOP_HOST` and the pins set in the sketch
- [ ] Sketch uploaded, `Camera ready.` shown, and the red LED goes off once connected
- [ ] `http://<board address>/capture` shows a clear picture of where the plate will be
- [ ] Tapping a tag prints `TAG ...` in the Serial Monitor
- [ ] `plate_gate.py` running on the gate laptop, and a registered vehicle with its tag assigned opens the barrier

## The gate screen (2.0 inch TFT on the ESP32-S3 board)

The gate's screen shows the mode (CAMERA or RFID), the direction (IN or OUT), the hint, and the server's answer, the same as the gate window.

**Wiring** (from the labels on the expansion board): BLK to IO42, RES to RST, SDA to IO40, CLK to IO41, CS to IO47, DC to IO39, VCC to 3V3, GND to GND.

**Steps**
1. In the Arduino IDE, install the libraries **Adafruit GFX Library** and **Adafruit ST7789**.
2. Board: **ESP32S3 Dev Module**. Open `esp32\gate_display\gate_display.ino`, select the board's COM port, and upload.
3. Close the Serial Monitor. Only one program can use the USB port at a time.
4. Find the COM port in Device Manager (Ports). For example COM6.
5. Start the gate test with the screen:
   ```
   python tools\gate_test_one_camera.py --backend http://localhost:8080 --camera 0 --display COM6
   ```
   Or set `GATE_DISPLAY=COM6` in the environment.

The screen only shows what the laptop sends. It doesn't make entry decisions, and it doesn't need Wi-Fi.
