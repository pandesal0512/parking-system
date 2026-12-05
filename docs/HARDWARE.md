# Connecting the gate hardware (for the hardware team)

The backend already has a door for the hardware. The hardware only has to do three things: **read the plate and the
RFID tag, send them to the backend, open the barrier if the answer is "allowed"**. All the rules (registered,
approved, reservation, penalties, capacity) stay in the backend, so the hardware never decides anything.

```
                  RFID tag tapped
                        │
ESP32-S3 camera board ──┤  picture of the plate + tag number
(one per lane: IN, OUT) │        │ Wi-Fi
                        │        ▼
                        │  gate laptop: tools/plate_gate.py (reads the plate from the picture, OCR)
                        │        │ POST /api/device/gate  {plate, rfidTag, direction}
                        │        ▼
                        │  backend: plate AND tag must be the same approved vehicle with a reservation
                        │        │ answer {allowed, message}
                        ▼        ▼
          barrier servo (IN board), green/red LED, buzzer
```

The manual **Gate** page in the web app stays as the fallback. It uses exactly the same rules.

## 1. What each part does

| Part                                                     | Job                                                                                                                                                                                                |
|----------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **ESP32-S3 camera board** (one per lane)                 | Reads the RFID tag, takes a picture of the plate, sends both to the gate laptop over Wi-Fi, then shows the answer: green or red LED, beep, and (IN board only) lifts the barrier. Decides nothing. |
| **RFID reader (RC522 / MFRC522)** on each board          | Reads the tag the driver taps. Each vehicle carries one tag.                                                                                                                                       |
| **Gate laptop** running `tools/plate_gate.py`            | Reads the plate from the picture (Python OCR, EasyOCR), asks the backend, sends the answer to the board. No camera or USB cable is connected to the laptop.                                        |
| **Backend**                                              | Makes the decision, writes the log, shows the board as Online on the Gate page.                                                                                                                    |
| **Vehicle sensor** (optional, IR obstacle or ultrasonic) | Tells the board a vehicle is at the gate even if the tag is not tapped. Without a tag, a refusal is expected while both are required.                                                              |

OCR is not done on the ESP32. The laptop does it. The backend does not care how the plate text was obtained, it just
needs the text and the tag number. Spaces, dashes and lower case in the plate are cleaned by the backend, so `abc-1234`
is fine. A tag is hex text such as `04A3B2C1`, and `04:a3:b2:c1` is cleaned to the same.

## 2. The rule: plate and tag together

By default **an entry needs both** the plate and the RFID tag, and they must belong to the **same** registered vehicle.
This stops a borrowed tag on another vehicle and a copied plate without the tag.

| Situation                                                            | Entry (`IN`)                                                                   | Exit (`OUT`)                                            |
|----------------------------------------------------------------------|--------------------------------------------------------------------------------|---------------------------------------------------------|
| Plate and tag read, same vehicle                                     | normal checks (approved, active owner, not suspended, not inside, reservation) | allowed                                                 |
| Only the plate, or only the tag                                      | refused: `INCOMPLETE_ID`                                                       | allowed (the vehicle is found by the one that was read) |
| Tag not registered to any vehicle                                    | refused: `UNKNOWN_TAG`                                                         | allowed                                                 |
| Plate and tag belong to different vehicles, or one is not registered | refused: `TAG_MISMATCH`                                                        | allowed                                                 |

The setting `app.gate.require-both` (default `true`) in `application.properties` decides this. With `false`, either
the plate or the tag is enough for an entry; if both are sent they still must agree. **Exits are always lenient**: a
vehicle is never trapped inside.

### Assigning a tag to a vehicle

Only the **super admin** assigns tags. In the web app, open the **People** page, open the person, go to the **Vehicle**
tab, and type the
tag number in the RFID tag field, then press **Save tag**. (The vehicle can be approved before or after.) To get the
number: tap the tag on any gate board with the Serial Monitor open (115200 baud). It prints `TAG 04A3B2C1`. Copy that
text. A tag can belong to only one vehicle. A vehicle without a tag
cannot enter while both are required.

## 3. Set up (once)

1. **Choose a device key** and start the backend with it. Use a long random value (20+ characters).
   Never commit it to git.
   - IntelliJ: Run > Edit Configurations > Environment variables: `DEVICE_API_KEY=your-long-random-key`
   - Or in `application-local.properties`: `app.device.api-key=your-long-random-key`
   Without a key the hardware endpoints are **off** (they answer 403).
2. **Same network.** The server computer running the backend, the gate laptop and the boards must be on the same Wi-Fi
   (a phone hotspot works). Find the gate laptop's address: Windows `ipconfig` (IPv4 Address, for example
   `192.168.1.20`).
   The boards send their pictures to `http://<gate laptop address>:8090`, **not** `localhost` (on the board, localhost
   is the board itself).
3. **Firewall.** Windows asks to allow Python (and Java on the server computer) on private networks the first time.
   Allow it. If a board cannot connect, this is the first thing to check. Test from a phone's browser:
   `http://192.168.1.20:8090/health` should show `{"ok": true}`.
4. **Test without hardware** using the scripts in this project:
    - The backend alone: `python tools/fake_gate.py --url http://localhost:8080 --key your-long-random-key`
      then type `ABC1234 04A3B2C1` (a plate and a tag). It prints `OPEN THE BARRIER` or `KEEP IT CLOSED` with the
      reason.
    - The plate reader with a photo: `python tools/plate_gate.py --test-image car.jpg --rfid 04A3B2C1 --direction IN`
      The dashboard shows the device as **Online** under "Gate hardware".

## 4. The API

Every request needs the header `X-Device-Key: <the key>` and `Content-Type: application/json`.
The key opens **only** `/api/device/**`, nothing else in the system.

### POST /api/device/gate : a vehicle is at the gate

```json
{ "deviceId": "gate-entry", "identifier": "ABC 1234", "rfidTag": "04A3B2C1", "direction": "IN" }
```

- `deviceId`: any name, letters/numbers/dot/underscore/dash, up to 40. Shown on the dashboard.
- `identifier`: the plate. Optional.
- `rfidTag`: the tag number in hex. Optional. At least one of `identifier` and `rfidTag` is required.
- `direction`: `IN` for the entrance device, `OUT` for the exit device. Fixed by where it is mounted.

Answer (HTTP 200 whether allowed or refused):

```json
{ "allowed": true, "reason": null, "message": "Entry recorded. The reservation ends Nov 19, 11:00 AM.",
  "direction": "IN", "identifier": "ABC1234", "ownerName": "Ana Cruz", "vehicleType": "CAR" }
```

- **`allowed: true` : open the barrier. `allowed: false` : keep it closed.** Show `message` on the screen.
- `reason` when refused: `INCOMPLETE_ID`, `UNKNOWN_TAG`, `TAG_MISMATCH`, `UNREGISTERED`, `VEHICLE_NOT_APPROVED`,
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

| HTTP | `code`                                     | Meaning                                                                  |
|------|--------------------------------------------|--------------------------------------------------------------------------|
| 401  | `INVALID_DEVICE_KEY`                       | Header missing or key wrong                                              |
| 403  | `DEVICE_API_DISABLED`                      | The server has no `DEVICE_API_KEY`                                       |
| 400  | `VALIDATION_FAILED` / `INVALID_IDENTIFIER` | Empty or malformed plate, tag or deviceId, or neither plate nor tag sent |

## 5. The gate laptop's reader service

`tools/plate_gate.py` listens on port 8090 (`--port` changes it). The boards call it. It is the only thing that talks to
the backend with the device key, so the key is **not** stored in the boards.

| Call              | What the board sends                                                                                                                                                                                                 | What comes back                                                                         |
|-------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| `POST /read`      | The JPEG picture as the body. Headers: `X-Direction: IN` or `OUT`, `X-Device-Id: gate-entry`, `X-Rfid: 04A3B2C1` (empty if no tag), `X-Reader-Token: <READER_TOKEN>` (only when `READER_TOKEN` is set on the laptop) | `{"allowed": true, "message": "Entry recorded...", "plate": "ABC1234", "reason": null}` |
| `POST /heartbeat` | Headers `X-Device-Id`, `X-Reader-Token`                                                                                                                                                                              | `{"ok": true}`                                                                          |
| `GET /health`     | nothing                                                                                                                                                                                                              | `{"ok": true}`                                                                          |

The reader answers 400 for a wrong direction, device id, tag or a missing picture, 401 for a wrong token, 413 for a
picture
over 3 MB. If the OCR finds no plate, only the tag goes to the backend, which refuses with `INCOMPLETE_ID` while both
are
required. If nothing at all was read the answer is `allowed: false` with reason `NO_READ`.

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

## 8. The boards: ESP32-S3 camera + RFID

We use **two ESP32-S3 camera boards**, one at the entrance and one at the exit. They run the same sketch,
`esp32/gate_controller/gate_controller.ino`. The only difference is `DIRECTION` and `DEVICE_ID` at the top (`"IN"` and
`"gate-entry"`, or `"OUT"` and `"gate-exit"`). Only the entrance board moves the barrier.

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

| Part                          | Connects to                                                                                                                                 | Sketch constant |
|-------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------|-----------------|
| Camera (OV2640, on the board) | The board's own camera connector. The sketch uses the commonly published Freenove ESP32-S3-WROOM CAM pin map. **Verify it for your board.** | `CAM_PIN_*`     |
| RC522 `SDA` (SS)              | GPIO 41                                                                                                                                     | `RFID_SS`       |
| RC522 `SCK`                   | GPIO 14                                                                                                                                     | `RFID_SCK`      |
| RC522 `MOSI`                  | GPIO 47                                                                                                                                     | `RFID_MOSI`     |
| RC522 `MISO`                  | GPIO 21                                                                                                                                     | `RFID_MISO`     |
| RC522 `RST`                   | GPIO 42                                                                                                                                     | `RFID_RST`      |
| RC522 `3.3V` and `GND`        | 3.3V (never 5V) and GND                                                                                                                     |                 |
| Barrier servo (SG90) signal   | GPIO 1 (IN board only). Power from 5V, share GND with the board                                                                             | `SERVO_PIN`     |
| Green LED + resistor          | GPIO 38                                                                                                                                     | `LED_GREEN`     |
| Red LED + resistor            | GPIO 39                                                                                                                                     | `LED_RED`       |
| Active buzzer                 | GPIO 40 (or `-1` for none)                                                                                                                  | `BUZZER`        |
| Vehicle sensor (optional)     | A free GPIO, LOW when a vehicle is in front. `-1` = none                                                                                    | `IR_PIN`        |

Pins already used by the camera cannot be used for anything else. On the ESP32-S3 also avoid pins 0, 19, 20, 45 and 46
(boot and USB) and any pin used by PSRAM on your module. Mount the camera 20 to 40 cm from the plate, level, with good
light, so the plate fills a good part of the picture.

## 9. Security notes

- The device key is a shared secret on a local network. It lives on the gate laptop (environment variable
  `DEVICE_API_KEY`), not in the boards. Keep it out of git and out of screenshots.
  Anyone who has it can send plates to the gate endpoint, so treat it like a password.
- The `READER_TOKEN` stops other devices on the Wi-Fi from sending pictures to the reader. It is in the sketch, so keep
  the
  sketch private and change the token if a board is lost.
- Plain HTTP on a private Wi-Fi is fine for this miniature model. Do not expose the backend or the reader to the
  internet.
- RFID tags can be copied. That is why the plate must match too.
- A device key can only call `/api/device/**`. It cannot read users, change capacity or see the dashboard.
