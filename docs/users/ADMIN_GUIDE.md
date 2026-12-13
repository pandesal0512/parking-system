# Admin guide: running the system after the developers have left

For the super admin and the parking managers. You do not need to know how to program. If something here does not match what you see, stop and ask your instructor or the school's IT person before changing anything.

## 1. What is what

| Part | What it is | Where it lives |
|---|---|---|
| **Server computer** | Runs the system and keeps all the data. If it is off, nothing works. | One computer, kept on during parking hours. Started with `deploy\run-server.bat`. |
| **Gate computer** | Reads plates with the cameras (and the RFID reader) and sends them to the server. | At the gate. Started with `deploy\run-gate-desk.bat`. |
| **Screen / boards** | The small gate screen and ESP32 boards. Optional. | At the gate. |
| **The website** | What everyone uses in a browser. | The server's address, for example `http://<server address>:8080`. |

Write the server's address here: ______________________

## 2. What each computer needs (requirements)

| Computer | Needs installed | Notes |
|---|---|---|
| **Server computer** (also the super admin's computer) | **Java 21**, **MySQL 8** (8.4 LTS works), the `deploy` folder with `parking-system-0.1.0.jar` | Windows 10 or 11. A normal laptop is enough; 8 GB of memory is comfortable. Needs a few GB of free disk for the database and photos, which grow every day. No Python needed. |
| **Gate computer** | **Python 3.12** with OpenCV and EasyOCR, the `tools` and `deploy` folders | Two USB cameras (each in its own USB port) and the USB RFID reader plugged in. Needs a few GB of free disk for the OCR libraries. Can be the same computer as the server. |
| **Everyone else** (students, faculty, staff, other managers, the admin on a phone) | **Nothing.** Just a web browser (Chrome, Edge, Firefox or Safari). | Must be connected to the router's Wi-Fi to reach the server. |
| **Network** | The router, with the server computer on a cable and a **reserved IP address** for it | The address of the server must never change. Reserve it in the router's settings (DHCP reservation). |

## 3. First-time installation (done once, by the person setting it up)

Detailed steps are in `docs/dev/DEPLOYMENT.md`. In short, on the **server computer**:
1. Install **Java 21**. Check: open Command Prompt, type `java -version`, it should say 21.
2. Install **MySQL 8**. Choose a root password and write it down. Let it start as a Windows service.
3. Create the empty database `parking_db` and the user `parking_app` with its own password (`docs/dev/DATABASE_SETUP.md`, step 2).
4. Copy the `deploy` folder to the computer (for example `C:\parking\deploy`) and put `parking-system-0.1.0.jar` inside it.
5. Open `run-server.bat` in Notepad and set your own database password, `JWT_SECRET` (long random text), the super admin password and the device key. Do not leave the example values.
6. Double-click `run-server.bat`. Windows asks about the firewall: allow it on **Private networks**. Wait for `Started ParkingApplication`.
7. Open `http://localhost:8080`, sign in as `superadmin` with the password you set, and change it when asked.
8. Reserve this computer's IP address in the router, and write the address in section 1 of this guide.

On the **gate computer** (`docs/dev/PYTHON_SETUP.md`, `docs/dev/DEPLOYMENT.md` section 3): install Python 3.12 and EasyOCR, copy the `tools` and `deploy` folders, plug in the cameras and the reader, run `py -3.12 tools\gate_desk.py --list-cameras` to find the camera numbers, set them and the server address in `run-gate-desk.bat`, and start it.

To check everything works: the dashboard shows the gate **Online**, and a test scan appears in **Gate activity** (or on **Field test**).

## 4. Looking after the server computer

The whole system stops when this computer sleeps, restarts or is shut down. Set it up once so that does not happen:
- **Never sleep.** Settings > System > Power > set "Plugged in, put my device to sleep after" to **Never**. Locking the screen is fine.
- **Keep it plugged in** and connected to the router by cable.
- **Do not close the `run-server.bat` window.** Minimize it. Closing it stops the system.
- **After a restart** (including Windows updates), open `run-server.bat` again. To start it automatically at sign-in, press `Win+R`, type `shell:startup`, and put a shortcut to `run-server.bat` there. MySQL starts by itself.
- **Set Windows updates to install outside parking hours**, and do not restart it in the middle of the day.
- **Avoid heavy work on it** (games, video editing) during parking hours, especially if the gate desk runs on the same computer.
- **Check the disk space** now and then. Photos and backups grow every day. The `backups` folder keeps 7 nightly copies; copy important ones to a USB stick and delete the old ones you no longer need.
- **Keep the computer somewhere safe and dry**, with a UPS or at least a surge protector if you can. A power cut during a restore or a backup is the one thing that can hurt.

## 5. Every day

**Start of the day**
1. Turn on the server computer and open `deploy\run-server.bat`. Wait until the window says the application has started. Leave the window open (closing it stops the system).
2. Turn on the gate computer and open `deploy\run-gate-desk.bat`.
3. Sign in on the website and open **Dashboard**. The gate devices should say *Online*.

**End of the day**
1. Open **Admin settings > Backup and restore** and press **Download backup**.
2. Copy that file to a USB stick or another computer. A backup that stays only on the server is lost if the server breaks.

The server also saves a backup by itself every night at 3:30 (the last 7 are kept), but a copy kept somewhere else is the one that saves you.

## 6. When something goes wrong

### I forgot the super admin password
You need to be at the server computer.
1. Close the server window (this stops the system).
2. Right-click `deploy\run-server.bat` > Edit (opens Notepad).
3. Find the line `set "SEED_ADMIN_PASSWORD=..."` and put a new password between the quotes (at least 10 characters, letters and numbers).
4. Add a new line just below it: `set "SEED_ADMIN_RESET=true"`
5. Save, then open `run-server.bat` again and wait for it to start.
6. Sign in as `superadmin` (or the username you use) with the new password. The system asks you to choose another password. Do that.
7. **Important:** close the server, remove the line `set "SEED_ADMIN_RESET=true"`, save, and start the server again. If you leave it, the password is reset on every start.

### A parking manager forgot their password
The super admin opens the staff accounts (Admin settings > Staff accounts) and resets it. The manager gets a temporary password and must choose a new one when signing in.

### A student, faculty or staff member forgot their password
A parking manager or the super admin finds the person (**All people**) and resets the password. The person gets a temporary password.

### The camera did not read the plate, or the gate is offline
The parking manager uses the **Gate** page:
- **Visitor entry** for someone without an account.
- **Manual override** to let a vehicle in by hand. It needs a short reason, which is saved in the log.
- **Record exit** next to a vehicle in the list when it leaves.

The RFID card still works as a backup if the camera fails, and the plate still works if the card fails. Either one is enough.

### The gate shows Offline on the dashboard
1. Is the gate computer on, and is `run-gate-desk.bat` window open? If not, open it.
2. Is the network cable or Wi-Fi connected on both computers? Both must be on the same router.
3. Close and reopen `run-gate-desk.bat`.
4. If it stays offline, use the manual steps above and tell the person who looks after the computers.

### The website does not open
1. Check that the server window (`run-server.bat`) is still open and has no red error message. If it closed, open it again and wait about a minute.
2. Check the server computer is on and connected to the network.
3. If the window shows an error about the database, MySQL is not running: start the MySQL service (Windows: Services > MySQL > Start), then start the server again.

### A plate was misread, or a card is lost
- A vehicle's plate or RFID card number is changed on its page by a parking manager or the super admin (**All people**, open the person, open the vehicle). Removing the card number turns the old card off.

### I deleted or changed something by mistake
Restore the most recent backup (see below). Everything created after that backup is lost, so the sooner you restore, the less you lose.

### The server computer broke, or I am moving to a new computer
1. On the new computer install Java 21 and MySQL 8, create an empty database `parking_db` and the database user, exactly as in `docs/dev/DEPLOYMENT.md` and `docs/dev/DATABASE_SETUP.md`.
2. Copy the `deploy` folder (with the jar) to the new computer. Open `run-server.bat` and wait for it to start. The system creates empty tables and the super admin account.
3. Sign in as super admin, open **Admin settings > Backup and restore**, choose **Restore from a backup file**, pick your latest backup, read the warning, and type RESTORE.
4. Sign in again. Everything is back as it was when the backup was made.

## 7. Restoring a backup (step by step)
1. Admin settings > **Backup and restore** > **Restore from a backup file...**
2. Choose the `.zip`. A window shows what the backup holds next to what the system holds now.
3. Read it. **Restoring replaces everything. Nothing is merged.** Whatever was created after the backup is deleted.
4. Type `RESTORE` and press the red button. Wait until it says finished. Do not close the page.
5. Sign in again.

The system saves a safety copy of the current data first, named `before-restore-...`, in the `backups` folder. If you restored the wrong file, restore that safety copy.

## 8. Keep these safe
- The super admin password, written on paper and kept by two responsible people (for example the instructor and the leader).
- The database password and the secret keys inside `run-server.bat` and `run-gate-desk.bat`. **Never post these files online or send them in chat.** If the project is ever put on GitHub or shared, change all passwords and keys first.
- Backups contain names, plates and photos. Keep them private.

## 9. People to ask
Fill this in before the developers leave.

| For | Who | Contact |
|---|---|---|
| Computers, network, router | | |
| The system itself (a developer who can still help) | | |
| The school office (accounts, policy) | | |

## 10. Do not
- Do not close the server or gate windows during parking hours.
- Do not restore a backup just to "see what is in it". It replaces everything.
- Do not edit the files in the `deploy` folder except as shown above.
- Do not leave `SEED_ADMIN_RESET` set after a password reset.
