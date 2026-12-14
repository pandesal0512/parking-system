# Current setup (what is running right now)

Last updated: 2026-12-14. This page describes only what works today: **a live ESP32 camera, reached through its address, read by the gate desk, in the field test and in normal operation (reservations)**. Anything not listed here is not part of the running setup.

## 1. The picture path

```
Logitech webcam
   |  USB
ESP32-S3 camera node (CAMERA-01)
   |  Wi-Fi, POST /api/v1/camera/frame  (one JPEG at a time, with its device id and key)
ESP32-S3 gateway (GATEWAY-01, 192.168.1.14)  keeps ONLY the newest frame
   |  Wi-Fi, GET /api/v1/camera/live  (one JPEG per request; 404 until the first frame arrives)
Gate computer: tools/gate_desk.py  (reads the plate with EasyOCR)
   |  HTTP, POST /api/device/gate with X-Device-Key
Server computer: Spring Boot + MySQL  (decides; records)
```

- The **server decides** allow or deny (or, in the field test, records the scan). No ESP32 decides anything.
- **One camera.** It serves whichever lane is picked in the gate desk (I = IN, O = OUT).
- Plate reading runs on the **gate computer**, not on an ESP32.
- `parking_stream_server.py` (the browser live view on port 5000) is only for looking at the picture. The gate desk does not need it.

## 2. Settings in `run-gate-desk.bat` on the gate computer

| Setting | Value | Meaning |
|---|---|---|
| `CAMERA_IN` | `still:http://192.168.1.14/api/v1/camera/live` | The ESP32 camera. `still:` means one JPEG per request (about 10 per second). |
| `CAMERA_OUT` | `none` | One camera only. |
| `DEVICE_API_KEY` | the same key as in `run-server.bat` | Lets the gate desk talk to the server. Never share it. |
| backend address | the server computer's address | Set by `--backend` or the existing line in the bat file. |

Optional: `CAMERA_KEY` and `CAMERA_ID` if the camera address ever needs a key header.

## 3. Starting, in this order

1. **Server computer:** start `run-server.bat` (MySQL running). Leave the window open; the computer must not sleep.
2. **Camera node and gateway:** power them. On the gate computer (PowerShell) check:
   `Invoke-RestMethod http://192.168.1.14/api/v1/camera/status`
   `available` must be `True` and `frame_count` must keep rising. If not, see section 6.
3. **Gate computer:** start `run-gate-desk.bat`. The window opens with "1 CAM". Press **I** (IN) or **O** (OUT) to say which lane the camera serves.
4. Hold a plate in front of the camera. It appears in the window and in the Field test page (or in the gate log in normal operation).

## 4. Using it

- **Field test ON:** every scan is let through and recorded on the **Field test** page with its photo. A yellow strip "FIELD TEST ON" shows on every staff page and in the gate desk window.
- **Field test OFF (normal operation):** the server applies the rules: registered vehicle, reservation, penalties. A plate that is not registered is refused.
- **RFID:** press **M** to put the lane in RFID mode. The reader types the card number like a keyboard, so the **gate desk window must be the active window** (clicked, in front). The camera itself does not need the window in front, but the program must be running.
- **Server unreachable during the field test:** scans are saved in the `scan-queue` folder and uploaded automatically when the server answers again (the strip shows how many are waiting). Outside the field test nothing is queued.
- **Keys:** I/O pick the lane, M camera or RFID mode, K one or two cameras, Q quit.

## 5. Limits seen so far

- The picture is about **320 x 240** and very small (about 6 KB). A clear printed plate read correctly at a short distance; real plates at the real gate distance still have to be measured.
- The terminal prints `Corrupt JPEG data: N extraneous bytes before marker 0xdN`. Some bytes in the picture are damaged somewhere between the webcam and the laptop. The picture still decodes. Cause not found yet.
- The plate reader can confuse **O and 0** (and I/1, B/8, S/5). A registered plate read with the wrong character is "not registered". Not handled yet.
- The gate computer was seen on a different subnet (`192.168.0.x`) from the ESP32 boards (`192.168.1.x`). On the final router everything must be on one subnet.
- Sleep, lock and screensaver must be off on the gate computer and the server computer.

## 6. If something is wrong

| What you see | Likely cause | What to do |
|---|---|---|
| The lane stays black | No new picture for 2 seconds: gateway off, camera node off or no frame yet | Run the `camera/status` command above. Power-cycle the camera node, then the gateway. Check the gate computer can reach `192.168.1.14` (`ping 192.168.1.14`). |
| `camera/status` says `available False`, `frame_count 0` | The camera node is not uploading | Check the camera node's serial monitor for "Upload complete". |
| The gate desk strip is red: "SERVER NOT REACHABLE" | Server off or network cable | Check the server computer and the cable. In the field test scans are queued meanwhile. |
| A card tap does nothing | The gate desk window is not active, or the lane is not in RFID mode | Click the window; press **M** until it says RFID. |
| A registered vehicle shows "Not registered" | The plate was read with a wrong character (for example O as 0) | Press **Fix** on the Field test row; in normal operation use the guard or the RFID card. |
