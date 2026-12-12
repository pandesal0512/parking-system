# Project context and change history (for an AI or a new developer taking over)

Written 2026-12-12 from the working conversation between the student team and their AI assistant. It records **what was
decided, what changed and why**, so a later session does not have to rediscover it. Where something is unverified, it says so.

## 0. How to read this
- Project: **Mabini Colleges IoT Campus Parking System**. Spring Boot 3 / Java 21, Flyway (latest migration **V19**),
  H2 or MySQL, plain JavaScript front end in `src/main/resources/static`, Python gate tools in `tools/`, optional ESP32 sketches in `esp32/`.
- **Nothing in the Java code was ever compiled or run by the assistant** (no Maven or network in its sandbox). Only Python
  tests (`tools/test_*.py`) and `node --check` / `javac` syntax checks were run. **Run `mvn test` before trusting any Java change.**
  The ESP32 sketches were also never compiled or run on hardware.
- Team preferences: send **only new or changed files**; mock up or summarise before big changes; "don't code yet" means
  planning only; concise answers; the user's own git tree is the source of truth (a groupmate once merged old files back, see section 7).
- Roles: `STAFF` = PARKING_MANAGER or SUPER_ADMIN; `SUPER_ADMIN_ONLY`; `DEVICE_ONLY` (the gate hardware, header `X-Device-Key`).

## 1. Gate hardware: what was decided and why (read this first)
| Question | Decision | Why |
|---|---|---|
| Plate camera vs RFID | **The plate camera is primary; the RFID card is the backup.** Either one is enough, never both required. | The proposal to the school says the cameras read plates, and the card is used only if the plate cannot be read. An earlier rule "plate AND card required" was removed (`app.gate.require-both`, `INCOMPLETE_ID` is kept but unused). |
| Who switches mode | The gate manager, with a key (M) in `tools/gate_desk.py`. | The manager decides when the plate reading is not working. |
| Cameras | **Two USB cameras, one for the IN lane and one for the OUT lane**, plus **one USB RFID reader**, all on the gate laptop (the laptop's own camera is not used). | The team leader's decision. |
| RFID reader type | A USB "keyboard wedge" reader: it beeps and **types the card number then Enter** into whatever window has focus. | Seen in the user's photo and description. So `gate_desk.py` reads typed keys (0-9, A-F) in its window; the window must be in front. The saved tag must equal what the reader types (`Identifiers.normalizeTag`, letters and numbers, 4-32 characters). The card shows `0000F7727` and `001,13191`; not yet confirmed which one the reader types. |
| Where the server runs | The backend (Spring Boot + MySQL) and the plate reading (EasyOCR) stay on PCs. **An ESP32 cannot host them.** | Explained to the team when they said "one ESP32 is for the server". |
| ESP32-S3 boards (3 of them) | Optional. The **TFT screen board is confirmed**; the other two (an RFID reader over Wi-Fi, and a barrier/LED/buzzer controller) are **later**. | With USB cameras on the laptop there is no job for an "image processor" board. |
| Network | The team's **own router**. The backend PC is on **ethernet**; ESP32 boards use Wi-Fi. | Stated by the user. |
| Screens | **One TFT** (2.0 inch 240x320, model LA064, assumed ST7789) over **Wi-Fi**, plus the **computer window** which always shows the result. The router gives the board the **same IP** (DHCP reservation). | Stated by the user. See `docs/SCREEN_BOARD.md`. |
| `gate_test_one_camera.py` | A **test tool only** (one laptop camera, before the USB cameras arrive). **`gate_desk.py` is the real deployment program.** | Stated by the user. The test tool has a USB `DisplayLink` to a serial-connected screen; the real desk uses Wi-Fi (`display_link.py`). |

Old ESP32 material (`esp32/gate_controller`, `esp32/gate_allowlist`, `tools/plate_sync.py`, `tools/test_plate_sync.py`) is
obsolete; the user had deleted it and a git merge brought it back. Docs for it carry a banner (GATE_SETUP.md, ESP32_SETUP.md).

## 2. How the gate works now (data flow)
1. `tools/gate_desk.py`: one window, IN camera left, OUT camera right (640x480). Keys: 1/2 pick a lane, M switches the picked lane CAMERA/RFID, Q quits.
2. CAMERA mode: OCR reads the plate (the two lanes take turns, one read every 6 frames); the same plate is not re-sent for **20 s** (`SAME_PLATE_COOLDOWN`). The lane fixes the direction (IN/OUT).
3. RFID mode: the typed card number is sent **with no direction**; the server decides.
4. Every send carries a **photo** (base64 JPEG): a plate read sends that lane's frame; a card tap sends both lanes side by side (the lane is unknown before the server decides).
5. `POST /api/device/gate` (header `X-Device-Key`): `{deviceId, direction?, identifier?, rfidTag?, photo?}`. Backend (`GateService.verifyDevice`): entry resolves the vehicle by plate first, tag as backup; a plate and a tag that belong to different vehicles give `TAG_MISMATCH`; exits are lenient. A tag with no direction goes to `autoByDevice`: the vehicle's latest visit decides (open visit = leave, otherwise admit), then the **RFID cooldown** applies.
6. The answer `{allowed, reason, message, direction, identifier, ...}` is shown in the computer window and sent to the TFT.
7. Device ids: `gate-entry` and `gate-exit` (the screen board is `gate-screen`). The Gate tab shows devices Online/Offline from heartbeats.

## 3. Features added in this phase, with the reason for each
- **Adjustable data retention (super admin).** Why: the security doc said retention needed school approval, and a fixed 30 days was too rigid. Settings `retention.logs-days` (30-3650, default 365), `retention.audit-days` (90-3650), `retention.rejected-cards-days` (30-3650, default 90), `retention.penalties-days` (30-3650, default 365). Changes are audited (SETTING_CHANGED); shortening shows a warning with counts first (`POST /api/admin/settings/retention-preview`). Penalties are deleted **by age**, not by "account deactivated", because the app cannot know whether a student is still enrolled; running suspensions live on the user row and are untouched. Nightly job `LogCleanupJob` -> `RetentionService.purge` writes a RETENTION_CLEANUP audit entry. Also audit now records sign-ins: LOGIN (staff roles only) and LOGIN_FAILED (`AuditService.recordSignIn`); no passwords are stored.
- **Gate photos (migration V18).** Why: the groupmates wanted extra security history. Stored as random-named JPEG files (`app.snapshots.dir`, default `uploads/gate-photos`), only JPEG up to 400 KB, a bad photo is ignored and never stops the gate. Staff view: `GET /api/manager/gate-photo/{name}` (audited GATE_PHOTO_VIEWED). Super admin delete: `DELETE /api/admin/gate-photo/{name}` (audited GATE_PHOTO_DELETED; the visit stays, the picture goes), shown as a trash-bin icon at the top right of the photo. Retention deletes photos with their visits.
- **RFID automatic IN/OUT + cooldown.** Why: the groupmates asked that the reader needs no manual direction and that a double tap is ignored. Setting `gate.rfid-cooldown-minutes` (default 15, range 1-60). A repeated tap inside the cooldown returns reason `COOLDOWN` ("Already scanned. Try again in N minute(s).") and is **not** written to the refused list. Trade-off accepted: an RFID exit inside the cooldown is blocked; the exit camera still works. The cooldown applies to RFID only; the plate cooldown stays at 20 s (the user said "leave it as is").
- **Profile picture (migration V19).** Why: groupmates' request; optional. JPG/PNG up to 2 MB, cut to a centred square, saved again as a 256x256 JPEG (this removes EXIF/GPS). Visible to the owner and to staff only (`GET /api/users/me/avatar`, `GET /api/manager/users/{id}/avatar`). `PUT/DELETE /api/users/me/avatar`. It is personal data and is listed in `docs/security-and-privacy.md`. There is **no account deletion** in the system yet; when one is added it must call `AvatarService.delete`.
- **"Reserve now?" popup: scrapped** by the groupmate. The parking-full warning already exists (`LOT_FULL` / "No space left").
- **TFT screen over Wi-Fi** (this update): `tools/display_link.py` (`WifiDisplay`, background thread, 1 s timeout, one warning when unreachable, newest update wins), `esp32/gate_display_wifi/gate_display_wifi.ino`, `tools/fake_display.py` (a pretend board that also draws the 320x240 screen to a PNG so the team can test **before the hardware exists**), `tools/test_display_link.py` (6 tests, pass), `deploy/run-gate.bat` (`DISPLAY_URL`, empty by default), `gate_desk.py` (`--display-url`, the hint returns a few seconds after an answer).
- Earlier (before this phase, all in the user's tree): registration card PDF flow with super admin approval, auto-reserve (default OFF), role split, an RFID tag per vehicle, DB-backed Admin settings (`RuntimeSettings`, table `app_settings`), a grouped sidebar (Today / Parking / People / System; `pages-control.js` is an unused leftover and can be removed).

## 4. Tests
- Java (not run by the assistant): `RfidGateTest`, `AdminSettingsTest`, `RetentionTest`, `GatePhotoAndAutoTest` (photos, access control, delete, auto direction, cooldown and its limits), `ProfilePictureTest`. They use `@SpringBootTest` + `@ActiveProfiles("h2")` and a per-test H2 database; the demo clock is `POST /api/admin/demo/time/advance {"minutes":n}` (super admin, `app.demo.time-control`).
- Python: `python tools\test_plate_logic.py` (18 pass) and `python tools\test_display_link.py` (6 pass).

## 5. Privacy and security notes that came out of the work
- Passwords are hashed; no API returns a hash. Gate photos and profile pictures are personal data: random file names, not served as static files, staff-only access, retention/removal paths exist (see `docs/security-and-privacy.md`).
- An old DB password, JWT secret, device key and admin password are in the repo history; rotate them if the repo is public. `deploy/run-gate.bat` contains a real device key and IP: keep it private. The screen sketch also holds the key: do not publish it with the real value.

## 6. Open items
- Not decided: apply the new **navy "GitHub-like" theme** to dark and light, or only dark (three preview screenshots were shown; no code changed).
- Delete the obsolete files in git (section 1) and `pages-control.js`.
- Confirm what the USB card actually types and that it matches the saved tag.
- The Audit log page has no h1 (offered, no answer).
- `docs/HARDWARE.md` and `docs/DEPLOYMENT.md` do not mention the screen board yet; `docs/SCREEN_BOARD.md` is the source.
- Boards A (RFID over Wi-Fi) and B (barrier, LEDs, buzzer) are optional later work; design them with the same `/api/device/gate` and `/api/device/heartbeat` calls.
- Run `mvn test`, and test the sketch on the real board.

## 7. Known problem: a git merge dropped pieces of the assistant's changes
The user's tree (src.zip of 2026-12-12) was missing (a) the photo-file deletion in `RetentionService`, (b) the `gate.rfid-cooldown-minutes` row in `pages-settings.js` (an early `return` made it unreachable), (c) a duplicate line and the row-update after delete in `pages-staff.js`. A repair zip (`merge-repairs.zip`) restores them. After any merge, re-check these three files.
