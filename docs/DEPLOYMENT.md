# Deployment guide: setting up the system on several devices

This guide is for the people who install and run the system at the school. It covers each device, what to install on it, what to copy to it, and which settings to change.

The system is made of parts that can run on different machines:

| Part | Runs on | Needs | Required? |
|---|---|---|---|
| **Server** (the web app and database) | One computer, the **server computer** | Java 21, MySQL 8, the project's `deploy` folder and jar | Yes |
| **Gate reader** (plate recognition) | One computer at the gate, the **gate computer** | Python 3.12 and the project's `tools` folder. No camera is connected to it | Yes |
| **Gate boards** (ESP32-S3 camera + RFID, one per lane) | At the entrance and at the exit. Each takes a picture of the plate, reads the RFID tag, and sends both to the gate computer over Wi-Fi. The entrance board moves the barrier | Arduino IDE to flash each board once | Yes, for the automatic gate |
| **Staff and user screens** | Any phone, tablet, or laptop with a browser | Same Wi-Fi as the server | Yes, for people using the system |

The server computer and the gate computer can be the same machine for testing. For the school, use two computers.

---

## 1. Values to write down before you start

Write these down once and keep the paper somewhere safe. The steps below refer to them by name.

| Name | What it is | Example | Your value |
|---|---|---|---|
| `SERVER_ADDRESS` | The server computer's IP address on the Wi-Fi, found with `ipconfig` | `192.168.0.151` | |
| `DB_PASSWORD` | Password for the database user `parking_app` | (you choose) | |
| `JWT_SECRET` | Long random text (32 or more characters) that signs login tokens | (you choose) | |
| `ADMIN_PASSWORD` | Password for the first `superadmin` account | (you choose) | |
| `DEVICE_KEY` | Secret the gate uses to talk to the server. It must be the same on the server and the gate | (you choose) | |
| `GATE_ADDRESS` | The gate computer's IP address on the Wi-Fi, found with `ipconfig`. The boards send their pictures there | `192.168.0.152` | |
| `READER_TOKEN` | Optional secret shared by the gate computer and the boards, so only your boards can send pictures | (you choose) | |
| `PYTHON` | How the gate computer runs Python 3.12, for example `py -3.12` or the full path to `python.exe` | | |

**Rules for these values**
- Passwords (`ADMIN_PASSWORD`, `DB_PASSWORD`) need at least 10 characters with letters and numbers, and must not be a common password.
- Use one `DEVICE_KEY` everywhere it appears. A mismatch is the most common reason the gate is refused.
- `SERVER_ADDRESS` must be the server computer's address, never `localhost`, on any device other than the server computer itself. `localhost` means "this computer" to whichever device reads it.
- If a computer's address changes (for example after a Wi-Fi reconnect), update every place it appears. Section 8 lists them.

---

## 2. The server computer

### 2.1 Install
1. **Java 21** (a Java runtime is enough). Check with `java -version` in a Command Prompt. It should show version 21.
2. **MySQL 8.0** Community Server. Installation and the database user are in `docs/DATABASE_SETUP.md`. Create the database `parking_db` and the user `parking_app` with the password `DB_PASSWORD`.

### 2.2 Copy the files
Copy the project's `deploy` folder to the server computer, for example `C:\parking\deploy`. Then copy the jar, `parking-system-0.1.0.jar`, into the same folder. The jar is built once on a developer's computer with `mvn clean package -DskipTests` (see the README).

The uploads folder (registration cards) is created next to the jar the first time a card is uploaded. Keep it on an encrypted drive (see section 7).

### 2.3 Set the server's values
Open `run-server.bat` in Notepad and set:

| Line | Set it to |
|---|---|
| `SPRING_DATASOURCE_URL` | Leave as is when the database is on the same computer. If MySQL is on another computer, use `jdbc:mysql://<that computer's address>:3306/parking_db?...` |
| `SPRING_DATASOURCE_PASSWORD` | `DB_PASSWORD` |
| `JWT_SECRET` | `JWT_SECRET` |
| `SEED_ADMIN_PASSWORD` | `ADMIN_PASSWORD` |
| `DEVICE_API_KEY` | `DEVICE_KEY` |

Leave `DEMO_SEED_DATA` and `DEMO_TIME_CONTROL` out, or set them to `false`, for real use.

### 2.4 Let other devices reach the server
1. Make sure the server computer is on the school's Wi-Fi (or the hotspot everyone uses). Do not use a guest network that blocks devices from talking to each other.
2. The first time the server runs, Windows asks whether to allow Java. Allow it on **Private networks**. If you missed the question, add a rule: Windows Defender Firewall > Advanced settings > Inbound Rules > New Rule > Port > TCP 8080 > Allow > Private.
3. Keep the server computer awake (turn off sleep while on duty).

### 2.5 Start
1. Double-click `run-server.bat`. Wait for `Started ParkingApplication`.
2. The super admin account is created on the first start with `ADMIN_PASSWORD`. The console prints a random password only if that value was left empty.
3. Sign in at `http://localhost:8080` on the server computer, or `http://SERVER_ADDRESS:8080` from any other device.

---

## 3. The gate computer

The gate computer runs the plate reader. The boards at the lanes send it their pictures over Wi-Fi. It needs no camera and no USB connection.

### 3.1 Install
1. **Python 3.12.** Install from python.org, tick "Add python.exe to PATH". Check with `py -3.12 --version`.
2. The OCR package (EasyOCR): follow `docs/PYTHON_SETUP.md`. Note the path of the Python you installed; this is your `PYTHON` value.
3. Allow Python through the Windows firewall on Private networks, so the boards can reach it (the prompt appears the first time the reader starts).

### 3.2 Copy the files
Copy the whole project folder to the gate computer (or at least the `tools` and `deploy` folders). The gate script is `tools\plate_gate.py`.

### 3.3 Set the gate's values
Open `deploy\run-gate.bat` in Notepad and set:

| Line | Set it to |
|---|---|
| `SERVER` | `http://SERVER_ADDRESS:8080` |
| `DEVICE_API_KEY` | `DEVICE_KEY` |
| `PYTHON` | your `PYTHON` value, for example `py -3.12` |
| `READER_TOKEN` | `READER_TOKEN`, or leave empty for none |

The reader listens on port 8090 (add `--port` to the command to change it). The boards use `GATE_ADDRESS` and that port.

### 3.4 Start
1. Start the server first (section 2.5).
2. Double-click `run-gate.bat`. Wait for `Ready.` The first start downloads the OCR models, which can take several minutes.

---

## 4. The gate boards (ESP32-S3 camera + RFID)

There is one board at the entrance (`DIRECTION "IN"`, `DEVICE_ID "gate-entry"`) and one at the exit (`"OUT"`, `"gate-exit"`). Flash `esp32\gate_controller\gate_controller.ino` on each (see `docs/ESP32_SETUP.md`), and set in the sketch:
- `WIFI_SSID` and `WIFI_PASS`: the Wi-Fi the board joins (2.4 GHz only).
- `LAPTOP_HOST`: `GATE_ADDRESS`, and `LAPTOP_PORT`: `8090`.
- `READER_TOKEN`: `READER_TOKEN`, or `""`.

The boards do not hold the device key. Only the gate computer talks to the server. The boards must be on the same Wi-Fi as the gate computer. Flash them from the gate computer, or from any computer with the Arduino IDE.

---

## 5. RFID tags

Each vehicle needs a tag. The super admin types the tag number into the vehicle in the web app (People page, open the person, Vehicle tab). The number is printed in the board's Serial Monitor when the tag is tapped (`TAG 04A3B2C1`). By default an entry needs the plate and the tag together. See `docs/HARDWARE.md`, section 2.

---

## 6. Staff and user devices

Nothing needs to be installed. Anyone on the same Wi-Fi opens a browser and goes to:

```
http://SERVER_ADDRESS:8080
```

- Super admin: sign in with the super admin account.
- Parking manager: the accounts created by the super admin under Admin settings > Staff accounts.
- Students, faculty, and personnel: register on the sign-in page.

A device outside the school's Wi-Fi cannot reach the server, which is intended.

---

## 7. Encryption and security on each device

Each computer that holds the system's data needs its own protection. Follow `docs/security-and-privacy.md`.

| Device | Holds personal data? | What to do |
|---|---|---|
| Server computer | Yes: database, registration cards, backups | Turn on disk encryption (BitLocker on Pro, or VeraCrypt otherwise). Keep recovery keys off the computer. |
| Gate computer | Plate numbers and tag numbers read from the boards (the pictures are not saved) | Encryption recommended if used for other things |
| The boards | No stored data | Nothing |
| USB sticks with backups | Yes | Encrypt them, or keep them locked away |

Each device's encryption is set up separately. Turning it on for one computer doesn't protect another.

---

## 8. Where the addresses appear

If `SERVER_ADDRESS` or `GATE_ADDRESS` changes, update each of these:

| File | Setting |
|---|---|
| `deploy\run-gate.bat` on the gate computer | `SERVER` |
| The ESP32 sketch of each board, if `GATE_ADDRESS` changed | `LAPTOP_HOST` (then flash it again) |
| Any bookmarks or saved links on staff devices | The address they open |

If the server computer's address changes often, set a fixed address for it in the router's settings (DHCP reservation). That avoids most of these updates.

---

## 9. Starting everything in order

1. Turn on the server computer. Start MySQL if it isn't running as a service.
2. Start `run-server.bat` on the server computer.
3. Start `run-gate.bat` on the gate computer. Wait for `Ready`.
4. Turn on both boards. Check the Gate page: the devices show **Online**.
5. Check the Gate page on a staff device.

---

## 10. Checking that it works

Do these once after setup, and again after any change.

- [ ] A staff device opens `http://SERVER_ADDRESS:8080` and the super admin signs in.
- [ ] A test student account signs in from another device.
- [ ] The Gate page shows the gate device as **Online**.
- [ ] A registered vehicle with its tag assigned, plate in front of the entrance board's camera and tag tapped, turns the green LED on and lifts the barrier, and the Gate page logs the visit.
- [ ] An unregistered plate or tag turns the red LED on and keeps the barrier closed.
- [ ] A tag on the wrong vehicle is refused (`TAG_MISMATCH`).
- [ ] `http://<board address>/capture` shows a clear picture of the plate position.

---

## 11. Troubleshooting

| Problem | Likely cause | What to do |
|---|---|---|
| A staff device can't open the site | Firewall or wrong address | Check the address with `ipconfig`. Allow port 8080 on Private networks (section 2.4). |
| The gate says the server isn't reachable | `SERVER` wrong, or the server isn't running | Check `SERVER` in `run-gate.bat` and that `run-server.bat` is running. |
| Gate requests are refused (403) | `DEVICE_KEY` differs between the server and the gate computer | Make them the same, in both launchers. |
| A board shows "Use the manual gate" | The board can't reach the gate computer | Check `LAPTOP_HOST`, `LAPTOP_PORT` and `READER_TOKEN` in the sketch, that `run-gate.bat` is running, and the Windows firewall for Python. |
| "Access denied" for the database | `DB_PASSWORD` differs from the MySQL user's password | Set the password again with `ALTER USER` (see `docs/DATABASE_SETUP.md`). |
| The address changed and nothing works | An old address is still in a file | Update every place in section 8. |
