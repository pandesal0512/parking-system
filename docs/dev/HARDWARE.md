# Connecting the gate hardware (for the hardware team)

The gate uses **two USB cameras (one for the IN lane, one for the OUT lane) and one USB RFID reader**, all plugged into
the gate laptop. The cameras read the plates. If a plate cannot be read, the gate manager switches that lane to the RFID
card. All the rules (registered, approved, reservation, penalties, capacity) stay in the backend, so the hardware never
decides anything.

```
   IN camera        OUT camera        USB RFID reader (types the card number + Enter)
        │ plate          │ plate                 │
        ▼                ▼                       ▼
   tools/gate_desk.py (one window, IN | OUT side by side; I/O = pick lane (1/2 also, unless a lane is in RFID mode), M = switch the lane's mode, K = one/two cameras)
        │ plate read: the lane decides IN or OUT         │ card tap: no direction, the server decides
        │ POST /api/device/gate  {plate or rfidTag, direction (plates only), photo}
        ▼
   backend: finds the vehicle, then the usual rules, saves the photo with the visit
        │ answer {allowed, message}
        ▼
   the window shows OPEN (green) or KEEP CLOSED (red) on that lane
```

The manual **Gate** page in the web app stays as the fallback. It uses exactly the same rules.

**Cameras.** Plug each camera into its **own USB port on the laptop** (not through a hub, cables 5 m or shorter). Run
`py -3.12 tools\gate_desk.py --list-cameras` to see the camera numbers (0 is usually the laptop's own camera), then put the
numbers in `CAMERA_IN` and `CAMERA_OUT` in `deploy\run-gate-desk.bat`. Each camera runs at 640x480, which is enough for a plate close up.

**One camera or two (automatic).** The desk detects what is plugged in. By default (`CAMERAS=auto`) it opens the IN camera and tries the OUT camera. If the OUT camera is found it runs in **two-camera mode**; if not, it runs in **one-camera mode** and says so. In one-camera mode the single camera serves the lane you pick with the I and O keys (I = IN, O = OUT), a plate it reads is sent with that lane's direction, and a card tap saves the camera's picture as it is. The window title of each lane shows `1 CAM` or `2 CAM`.
- Press **K** in the window to switch while it runs: from one camera to two (it tries to open the OUT camera, so plug it in first), or from two to one.
- To force a mode, set `CAMERAS=one` (single camera, never looks for a second), `CAMERAS=two` (both cameras required, refuses to start without them) or `CAMERAS=auto` in `deploy\run-gate-desk.bat`.
- `CAMERA_OUT=none` also means one camera. Keep the real OUT number in `CAMERA_OUT` so the desk can find the second camera later.

**Photos.** Every send carries a photo so that Gate activity has a picture for each entry, exit and refusal. A plate read
saves that lane's picture. A card tap is sent with both cameras side by side (the desk cannot know the lane before the server decides); the server then keeps only the IN or OUT half. A card that is refused before a direction is known (for example an unknown card) keeps both halves. Photos are only visible to the parking manager and the super admin (Gate activity > Photos), and are deleted
with the visit by the retention cleanup.

**Card in and out.** A card does not need a direction: a card that is outside enters, a card that is inside leaves. The same
card tapped again within the cooldown (default 15 minutes, Admin settings > Gate > RFID card cooldown, 1 to 60) is ignored
with "Already scanned" and is not written to the refused list. This stops a double tap from signing the car in and straight
out again. The plate cooldown is separate (the same plate is not re-sent within 20 seconds).

## 1. What each part does

| Part | Job |
|---|---|
| **IN camera and OUT camera** (USB) | Show the plates of the two lanes to the gate desk program. |
| **USB RFID reader** | Works like a keyboard. When a card is tapped it beeps and types the card number, then Enter. |
| **Gate desk** (`tools/gate_desk.py`, started by `deploy\run-gate-desk.bat`) | A lane in CAMERA mode reads the plate (EasyOCR) and sends it with the lane's direction. A lane in RFID mode accepts the card number typed by the reader and sends it as the tag with no direction. Keys: **1 / 2** pick the lane, **M** switches the picked lane CAMERA/RFID, **Q** quits. The camera of a lane can also be the **ESP32 camera through the gateway**: set `CAMERA_IN=still:http://192.168.1.14/api/v1/camera/live` in `run-gate-desk.bat` (`still:` = one JPEG per request, polled about 10 times a second by `tools/http_camera.py`; without the prefix an address is opened as a continuous MJPEG stream). If no new picture arrives for 2 seconds the lane goes black and nothing is read. That camera currently sends about 320x240 at very low quality (a few KB), which is NOT enough to read plates: raise its JPEG quality/resolution (the gateway cap is 55 KB) and test with a printed plate before relying on it; keep the USB camera as the fallback. All devices, including the gate computer, must be on the same subnet (the router's). A yellow strip at the top shows when the field test is ON; during the field test, scans taken while the server is unreachable are saved in `scan-queue/` and uploaded later (see FIELD_TEST_RUNBOOK). The window must be in front for the reader's typing and the keys to work. |
| **Backend** | Makes the decision, writes the log, shows the device as Online on the Gate page. |

The backend does not care how the plate text was obtained, it just needs the text or the tag number. Spaces, dashes and
lower case in the plate are cleaned by the backend, so `abc-1234` is fine. A tag is letters and numbers such as
`04A3B2C1` or `0013131391`, and `04:a3:b2:c1` is cleaned to the same.

## 2. The rule: the plate first, the card as the backup

The camera is the normal way in. If the plate cannot be read, the gate manager presses **M** and the driver taps the
card. One of the two is enough. Both are never required.

| Situation | Entry (`IN`) | Exit (`OUT`) |
|---|---|---|
| Plate read (camera mode) | the vehicle is found by its plate, then the normal checks (approved, active owner, not suspended, not inside, reservation) | allowed |
| Card tapped (RFID mode) | the vehicle is found by its card, then the same checks | allowed |
| Plate not registered | refused: `UNREGISTERED` | allowed |
| Card not registered to any vehicle | refused: `UNKNOWN_TAG` | allowed |
| Both are sent (not by the gate desk) and belong to different vehicles | refused: `TAG_MISMATCH` | allowed |

**Exits are always lenient**: a vehicle is never trapped inside.

### Assigning a card to a vehicle

Only the **super admin** assigns cards. In the web app, open the **People** page, open the person, go to the **Vehicle**
tab, click the RFID tag field and **tap the card on the reader**: the number types itself into the field. Press
**Save tag**. (The vehicle can be approved before or after.) The saved number must be exactly what the reader types, which
may be different from the numbers printed on the card. A card can belong to only one vehicle. A vehicle without a card
can still enter by its plate.

## 3. Set up (once)

1. **Choose a device key** and start the backend with it. Use a long random value (20+ characters).
   Never commit it to git.
   - IntelliJ: Run > Edit Configurations > Environment variables: `DEVICE_API_KEY=your-long-random-key`
   - Or in `application-local.properties`: `app.device.api-key=your-long-random-key`
   Without a key the hardware endpoints are **off** (they answer 403).
2. **Same network.** The server computer running the backend and the gate laptop must be on the same Wi-Fi
   (a phone hotspot works). Find the server's address with Windows `ipconfig` (IPv4 Address, for example
   `192.168.0.151`). This is the `SERVER` value in `deploy\run-gate-desk.bat`, **not** `localhost`.
3. **Firewall.** Windows asks to allow Java on the server computer on private networks the first time. Allow it.
4. **Test without hardware** using the scripts in this project:
   - The backend alone: `python tools/fake_gate.py --url http://localhost:8080 --key your-long-random-key`
     then type `ABC1234 04A3B2C1` (a plate and a tag). It prints `OPEN THE BARRIER` or `KEEP IT CLOSED` with the reason.
   - The whole gate desk: start `deploy\run-gate-desk.bat` on the gate laptop (it sets `DEVICE_API_KEY` and runs `tools\gate_desk.py`).
   The dashboard shows the device as **Online** under "Gate hardware".

## 4. The API

Every request needs the header `X-Device-Key: <the key>` and `Content-Type: application/json`.
The key opens **only** `/api/device/**`, nothing else in the system.

### POST /api/device/gate : a vehicle is at the gate

```json
{ "deviceId": "gate-entry", "identifier": "ABC 1234", "rfidTag": "04A3B2C1", "direction": "IN", "photo": "<JPEG as base64>" }
```

- `deviceId`: any name, letters/numbers/dot/underscore/dash, up to 40. Shown on the dashboard.
- `identifier`: the plate. Optional.
- `rfidTag`: the tag number in hex. Optional. At least one of `identifier` and `rfidTag` is required.
- `direction`: `IN` for the entrance device, `OUT` for the exit device. Optional: when it is left out (a card tap) the server decides, using the vehicle's last visit, and applies the RFID cooldown (reason `COOLDOWN`).
- `photo`: optional JPEG as base64, up to about 400 KB. Anything that is not a JPEG is ignored (the gate still answers).
- `photoLayout`: optional. `"BOTH"` says the photo holds the IN lane on the left and the OUT lane on the right (what `gate_desk.py` sends for a card tap). The server keeps only the half of the lane it decided on. Leave it out for a normal photo.

Answer (HTTP 200 whether allowed or refused):

```json
{ "allowed": true, "reason": null, "message": "Entry recorded. The reservation ends Nov 19, 11:00 AM.",
  "direction": "IN", "identifier": "ABC1234", "ownerName": "Ana Cruz", "vehicleType": "CAR" }
```

- **`allowed: true` : open the barrier. `allowed: false` : keep it closed.** Show `message` on the screen.
- `reason` when refused: `UNKNOWN_TAG`, `TAG_MISMATCH`, `UNREGISTERED`, `VEHICLE_NOT_APPROVED`,
  `ACCOUNT_DISABLED`, `ACCOUNT_SUSPENDED`, `ALREADY_INSIDE`, `NO_RESERVATION`, `LOT_FULL`.
- **Exits are always allowed** (`direction: OUT`): a vehicle is never trapped inside. `reason` may be
  `OVERSTAY` (it stayed late, the penalty is applied) or `NO_ENTRY_RECORD` (the vehicle was never recorded
  inside). Open the barrier for both.

### POST /api/device/heartbeat : "I am alive"

```json
{ "deviceId": "gate-entry" }
```

The boards send it to the gate laptop every 10 seconds and the laptop passes it on. The dashboard shows **Online** if
the device was heard in the last 30 seconds, **Offline** otherwise (`app.device.online-seconds`). Every `/gate` call
also counts.

`GET /api/device/allowed-plates` still exists in the backend but the boards and tools no longer use it.

### Errors

| HTTP | `code` | Meaning |
|---|---|---|
| 401 | `INVALID_DEVICE_KEY` | Header missing or key wrong |
| 403 | `DEVICE_API_DISABLED` | The server has no `DEVICE_API_KEY` |
| 400 | `VALIDATION_FAILED` / `INVALID_IDENTIFIER` | Empty or malformed plate, tag or deviceId, or neither plate nor tag sent |

## 5. Optional: the reader service for ESP32 boards

*Not used by the gate desk.* This is only for the alternative setup with ESP32-S3 camera boards (see `docs/ESP32_SETUP.md`).

`tools/plate_gate.py` listens on port 8090 (`--port` changes it). The boards call it. It is the only thing that talks to
the backend with the device key, so the key is **not** stored in the boards.

| Call | What the board sends | What comes back |
|---|---|---|
| `POST /read` | The JPEG picture as the body. Headers: `X-Direction: IN` or `OUT`, `X-Device-Id: gate-entry`, `X-Rfid: 04A3B2C1` (empty if no tag), `X-Reader-Token: <READER_TOKEN>` (only when `READER_TOKEN` is set on the laptop) | `{"allowed": true, "message": "Entry recorded...", "plate": "ABC1234", "reason": null}` |
| `POST /heartbeat` | Headers `X-Device-Id`, `X-Reader-Token` | `{"ok": true}` |
| `GET /health` | nothing | `{"ok": true}` |

The reader answers 400 for a wrong direction, device id, tag or a missing picture, 401 for a wrong token, 413 for a picture
over 3 MB. If the OCR finds no plate, only the tag goes to the backend, which then uses the tag. If nothing at all was read the answer is `allowed: false` with reason `NO_READ`.

Set a `READER_TOKEN` (an environment variable on the laptop and the same text in the sketch) so only your boards can
send pictures.

## 6. What the hardware must do when something goes wrong

- **Cannot reach the laptop or the backend, or any error / timeout: keep the barrier CLOSED** and show red /
  "Use the manual gate". Never open by default. Security then types the plate in the web app's Gate page and lifts the
  barrier by hand.
- The sketch waits up to 20 seconds for the laptop, because the first plate read after start-up is slow.
- If the OCR is unsure about a plate, do not guess. A wrong plate is refused and appears in the log of refused entries.
  The driver taps again.

## 7. Visitors and manual entries (known gap)

A visitor has no registered plate or tag, so the hardware is refused and the barrier stays closed.
Security records the visitor on the **Gate** page (name, plate, reason). **The web page only records the
entry; it does not move the servo.** For now security lifts the barrier by hand. If the team wants the
servo to open for manual entries too, the backend can add a "pending open" command that the board checks with
each heartbeat. Ask for it if needed.

## 8. Optional: ESP32-S3 camera boards

*Not used by the gate desk. Kept for a possible later upgrade.*

We use **two ESP32-S3 camera boards**, one at the entrance and one at the exit. They run the same sketch,
`esp32/gate_controller/gate_controller.ino`. The only difference is `DIRECTION` and `DEVICE_ID` at the top
(`"IN"` and `"gate-entry"`, or `"OUT"` and `"gate-exit"`). Only the entrance board moves the barrier.

Step by step (full walkthrough in `docs/ESP32_SETUP.md`):

1. Install the Arduino IDE (it is only the tool that flashes the board), the ESP32 board package, and the libraries
   **ArduinoJson** (version 7), **ESP32Servo** and **MFRC522**.
2. Wire the RFID reader, LEDs, buzzer and servo (table below).
3. Open the sketch and fill in the block at the top: `DIRECTION`, `DEVICE_ID`, Wi-Fi name and password,
   `LAPTOP_HOST` (the gate laptop's address), `LAPTOP_PORT`, `READER_TOKEN`, and the pins.
4. Flash it. Open the Serial Monitor (115200 baud). It prints the board's address and `Camera ready.`
5. Open `http://<board address>/capture` in a browser to see what the camera sees. Aim it at where the plate will be.
6. Run the reader on the gate laptop: `python tools/plate_gate.py`, then tap a tag.

### Wiring (pin numbers are placeholders: check them against your board's pin table)

| Part | Connects to | Sketch constant |
|---|---|---|
| Camera (OV2640, on the board) | The board's own camera connector. The sketch uses the commonly published Freenove ESP32-S3-WROOM CAM pin map. **Verify it for your board.** | `CAM_PIN_*` |
| RC522 `SDA` (SS) | GPIO 41 | `RFID_SS` |
| RC522 `SCK` | GPIO 14 | `RFID_SCK` |
| RC522 `MOSI` | GPIO 47 | `RFID_MOSI` |
| RC522 `MISO` | GPIO 21 | `RFID_MISO` |
| RC522 `RST` | GPIO 42 | `RFID_RST` |
| RC522 `3.3V` and `GND` | 3.3V (never 5V) and GND | |
| Barrier servo (SG90) signal | GPIO 1 (IN board only). Power from 5V, share GND with the board | `SERVO_PIN` |
| Green LED + resistor | GPIO 38 | `LED_GREEN` |
| Red LED + resistor | GPIO 39 | `LED_RED` |
| Active buzzer | GPIO 40 (or `-1` for none) | `BUZZER` |
| Vehicle sensor (optional) | A free GPIO, LOW when a vehicle is in front. `-1` = none | `IR_PIN` |

Pins already used by the camera cannot be used for anything else. On the ESP32-S3 also avoid pins 0, 19, 20, 45 and 46
(boot and USB) and any pin used by PSRAM on your module. Mount the camera 20 to 40 cm from the plate, level, with good
light, so the plate fills a good part of the picture.

## 9. Security notes

- The device key is a shared secret on a local network. It lives on the gate laptop (environment variable
  `DEVICE_API_KEY`), not in the boards. Keep it out of git and out of screenshots.
  Anyone who has it can send plates to the gate endpoint, so treat it like a password.
- The `READER_TOKEN` stops other devices on the Wi-Fi from sending pictures to the reader. It is in the sketch, so keep the
  sketch private and change the token if a board is lost.
- Plain HTTP on a private Wi-Fi is fine for this miniature model. Do not expose the backend or the reader to the internet.
- RFID tags can be copied. That is why the plate must match too.
- A device key can only call `/api/device/**`. It cannot read users, change capacity or see the dashboard.

## RFID reader and the keyboard (important)
The USB card reader works like a keyboard: it types the card number and presses Enter into the **focused gate-desk window**. So: keep the window in front, set the lane to **RFID** mode with **M** (a lane in CAMERA mode ignores typed card numbers), and do not type anything else. A card tap is not "automatic" in CAMERA mode.
While a lane is in RFID mode the digits 1 and 2 belong to the card number, so pick lanes with **I** and **O**. (Earlier versions used only 1/2, which dropped every 1 and 2 from a card number. Fixed on 2026-12-13.)
