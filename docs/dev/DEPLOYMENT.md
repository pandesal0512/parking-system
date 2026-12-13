# Deployment guide: setting up the system on several devices

This guide is for the people who install and run the system at the school. It covers each device, what to install on it, what to copy to it, and which settings to change.

The system is made of parts that can run on different machines:

| Part | Runs on | Needs | Required? |
|---|---|---|---|
| **Server** (the web app and database) | One computer, the **server computer** | Java 21, MySQL 8, the project's `deploy` folder and jar | Yes |
| **Gate desk** (plate camera + RFID backup) | One computer at the gate, the **gate computer** | Python 3.12 with OpenCV and EasyOCR, the project's `tools` folder, a camera (the laptop's or a phone's) and the USB RFID reader | Yes |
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
2. **MySQL 8.0** Community Server. Installation and the database user are in `docs/dev/DATABASE_SETUP.md`. Create the database `parking_db` and the user `parking_app` with the password `DB_PASSWORD`.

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

The gate computer runs the gate desk: it reads the plate from the camera and, when the gate manager switches to RFID, the card typed by the USB reader.

### 3.1 Install
1. **Python 3.12.** Install from python.org, tick "Add python.exe to PATH". Check with `py -3.12 --version`.
2. The OCR package (EasyOCR): follow `docs/dev/PYTHON_SETUP.md`. Note the path of the Python you installed; this is your `PYTHON` value.
3. Plug in the two USB cameras (one per lane, each in its own USB port) and the USB RFID reader.

### 3.2 Copy the files
Copy the whole project folder to the gate computer (or at least the `tools` and `deploy` folders). The gate program is `tools\gate_desk.py`.

### 3.3 Set the gate's values
Open `deploy\run-gate-desk.bat` in Notepad and set:

| Line | Set it to |
|---|---|
| `SERVER` | `http://SERVER_ADDRESS:8080` |
| `DEVICE_API_KEY` | `DEVICE_KEY` |
| `PYTHON` | your `PYTHON` value, for example `py -3.12` |
| `CAMERA_IN`, `CAMERA_OUT` | the camera numbers of the IN and OUT lane. Find them with `py -3.12 tools\gate_desk.py --list-cameras` (0 is usually the laptop's own camera) |

The gate window needs OpenCV (`cv2`) and EasyOCR, see `docs/dev/PYTHON_SETUP.md`. Keep the window in front: the RFID reader types into it, and the keys 1/2 (pick the IN or OUT lane), M (switch that lane CAMERA/RFID) and Q (quit) only work there.

### 3.4 Start
1. Start the server first (section 2.5).
2. Double-click `run-gate-desk.bat`. One window opens with the IN camera on the left and the OUT camera on the right. The first start downloads the OCR models, which can take several minutes.

---

## 4. The camera and the RFID reader

Plug the USB RFID reader into the gate computer. It needs no driver: it types the card number like a keyboard, then Enter. Plug the two USB cameras into their own USB ports on the laptop (not a hub). Place each camera so the plate of a waiting vehicle is clear and well lit. Normal operation is CAMERA mode. If a lane cannot read the plate, the gate manager presses **1** or **2** to pick that lane and **M** to switch it to RFID, and the driver taps the card. A card needs no direction: outside means in, inside means out, and a second tap within the cooldown (Admin settings > Gate, default 15 minutes) is ignored. Every entry, exit and refusal saves a photo, shown to staff in Gate activity.

---

## 5. RFID tags

Each vehicle needs a tag. The super admin types the tag number into the vehicle in the web app (People page, open the person, Vehicle tab). Click the tag field and tap the card on the reader: the number types itself in. The saved number must be exactly what the reader types. One of the two (plate or card) is enough for an entry. See `docs/dev/HARDWARE.md`, section 2.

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

Each computer that holds the system's data needs its own protection. Follow `docs/dev/security-and-privacy.md`.

| Device | Holds personal data? | What to do |
|---|---|---|
| Server computer | Yes: database, registration cards, backups | Turn on disk encryption (BitLocker on Pro, or VeraCrypt otherwise). Keep recovery keys off the computer. |
| Gate computer | Plate numbers and card numbers it read (the pictures are not saved) | Encryption recommended if used for other things |
| USB sticks with backups | Yes | Encrypt them, or keep them locked away |

Each device's encryption is set up separately. Turning it on for one computer doesn't protect another.

---

## 8. Where the addresses appear

If `SERVER_ADDRESS` changes, update each of these:

| File | Setting |
|---|---|
| `deploy\run-gate-desk.bat` on the gate computer | `SERVER` |
| Any bookmarks or saved links on staff devices | The address they open |

If the server computer's address changes often, set a fixed address for it in the router's settings (DHCP reservation). That avoids most of these updates.

---

## 9. Starting everything in order

1. Turn on the server computer. Start MySQL if it isn't running as a service.
2. Start `run-server.bat` on the server computer.
3. Start `run-gate-desk.bat` on the gate computer. Wait for `Ready`.
4. Check the Gate page: the gate desk shows **Online** after its first read.

---

## 10. Checking that it works

Do these once after setup, and again after any change.

- [ ] A staff device opens `http://SERVER_ADDRESS:8080` and the super admin signs in.
- [ ] A test student account signs in from another device.
- [ ] The Gate page shows the gate device as **Online**.
- [ ] In CAMERA mode, a registered vehicle with a reservation in front of the camera shows a green OPEN, and the Gate page logs the visit.
- [ ] An unregistered plate shows a red KEEP CLOSED.
- [ ] Press M for RFID mode and tap a registered card: green OPEN. An unknown card is refused (`UNKNOWN_TAG`).

---

## 11. Troubleshooting

| Problem | Likely cause | What to do |
|---|---|---|
| A staff device can't open the site | Firewall or wrong address | Check the address with `ipconfig`. Allow port 8080 on Private networks (section 2.4). |
| Gate requests are refused (403) | `DEVICE_KEY` differs between the server and the gate computer | Make them the same, in both launchers. |
| The window says "Backend not reachable" | The server isn't running, or `SERVER` is wrong | Check `SERVER` in `run-gate-desk.bat` and that `run-server.bat` is running. |
| The card number does nothing | The gate window is not in front, or the mode is CAMERA | Click the window, press 1 or 2 and then M until the lane says RFID. |
| "Access denied" for the database | `DB_PASSWORD` differs from the MySQL user's password | Set the password again with `ALTER USER` (see `docs/dev/DATABASE_SETUP.md`). |
| The address changed and nothing works | An old address is still in a file | Update every place in section 8. |

---

## 12. After the system is running: backups and who to ask

- **Backups.** The super admin downloads a backup at the end of each day in **Admin settings > Backup and restore** and copies it to a USB stick. The server also saves one every night at 3:30 in the `backups` folder (the last 7 are kept). A restore replaces everything and asks for confirmation. See `docs/users/BACKUP.md`.
- **Keep `backups` and `uploads` out of Git and off any shared folder.** They hold people's names, plates, photos and registration cards.
- **Forgotten super admin password, gate offline, moving to a new computer:** see `docs/users/ADMIN_GUIDE.md`. It is written for the people who run the system day to day.
- **Launchers.** `run-gate-desk.bat` is the real gate program (two USB cameras, RFID backup, optional Wi-Fi screen). `run-gate.bat` is only the one-camera test tool.
