"""
Gate desk for TWO USB cameras (one on the IN lane, one on the OUT lane) and ONE USB RFID reader.

  Each lane has a mode:
    CAMERA  the lane's camera reads the plate (OCR). The lane decides IN or OUT.
    RFID    the USB reader types the card's number and then Enter. The server decides IN or OUT:
            a card that is outside enters, a card that is inside leaves.
  The plate is used first. The RFID card is the backup when the camera has trouble.

Every send also carries a photo, so Gate activity in the web app has a picture of each entry, exit and refusal.
A plate read sends that lane's picture. An RFID tap sends both cameras side by side (IN | OUT).

The result is also sent to the TFT screen board over Wi-Fi when --display-url is given (esp32/gate_display_wifi).
The computer window always shows it. If the board is off, the gate keeps working.

Field test: a yellow strip shows when the field test is ON. If the server cannot be reached during the field test,
scans are saved in the scan-queue folder and uploaded, with their real time, when the server answers again.

Keys in the Gate desk window:
  1 / 2   pick the IN / OUT lane
  M       switch the picked lane CAMERA / RFID
  Q, Esc  quit

Find the camera numbers first:
    python tools\\gate_desk.py --list-cameras
Then run (the backend must be running, DEVICE_API_KEY must equal the server's key):
    set DEVICE_API_KEY=GateKey2026Mabini
    python tools\\gate_desk.py --backend http://192.168.0.151:8080 --camera-in 1 --camera-out 2 --display-url http://192.168.0.160
"""
import argparse
import base64
import os
import sys
import time

import cv2
import numpy as np

from display_link import WifiDisplay
from http_camera import HttpStillCamera, is_still_source
from plate_gate import ask_backend, load_ocr
from plate_logic import build_gate_payload, normalize_tag, pick_plate
from scan_queue import DeskWatcher, ScanQueue, fetch_field_test

CAMERA, RFID = "CAMERA", "RFID"
IN, OUT = "IN", "OUT"
LANE_W, LANE_H = 640, 480       # two cameras at 640x480 are light on the USB bus and fine for a plate up close
PHOTO_W, PHOTO_H = 320, 240     # size of one lane in a saved photo (small file, still clear enough)
PAUSE_AFTER_ANSWER = 4.0        # seconds a lane waits after an answer before it reads again
READ_EVERY_N_FRAMES = 6         # OCR is slow, so a frame is read every few frames, the lanes take turns
SAME_PLATE_COOLDOWN = 20.0      # a car waiting in front of a camera must not be sent (and logged) again and again
KEY_M, KEY_Q, KEY_ESC, KEY_1, KEY_2 = ord("m"), ord("q"), 27, ord("1"), ord("2")
KEY_LANE_IN, KEY_LANE_OUT = ord("i"), ord("o")   # pick a lane with a letter, because 1 and 2 are digits a card number can contain
KEY_CAMERAS = ord("k")          # switch between one camera and two cameras (not a..f: the RFID reader types those)
ENTER_KEYS = (13, 10)           # most readers send Enter as CR; some as LF
STRIP_H = 34                    # the status strip above the two lanes (field test, offline queue)


def open_camera(source):
    """On Windows DirectShow opens USB cameras faster and more reliably than the default."""
    if is_still_source(source):        # still:http://...  one JPEG per request (the ESP32 gateway), see http_camera.py
        return HttpStillCamera(source, api_key=os.environ.get("CAMERA_KEY", ""), device_id=os.environ.get("CAMERA_ID", ""))
    src = int(source) if str(source).isdigit() else source
    cam = cv2.VideoCapture(src, cv2.CAP_DSHOW) if isinstance(src, int) and sys.platform == "win32" else cv2.VideoCapture(src)
    if cam.isOpened():
        cam.set(cv2.CAP_PROP_FRAME_WIDTH, LANE_W)
        cam.set(cv2.CAP_PROP_FRAME_HEIGHT, LANE_H)
    return cam


def list_cameras():
    """Tries camera numbers 0-7 and saves one picture of each that works, so you can SEE which number is which."""
    print("Looking for cameras (this takes a few seconds)...")
    folder = "camera-check"
    os.makedirs(folder, exist_ok=True)
    found = 0
    for i in range(8):
        cam = open_camera(i)
        frame = None
        if cam.isOpened():
            for _ in range(8):              # the first frames of a camera are often dark: let it settle
                ok, frame = cam.read()
        cam.release()
        if frame is not None:
            found += 1
            path = os.path.join(folder, f"camera-{i}.jpg")
            cv2.imwrite(path, frame)
            print(f"  camera {i}: works, picture {frame.shape[1]}x{frame.shape[0]}  ->  look at {os.path.abspath(path)}")
    if not found:
        print("  no camera found. Check the USB cables and close apps that use a camera.")
    print("Open the pictures in the camera-check folder to see which number is which camera.")
    print("Number 0 is usually the laptop's own camera. A picture with the OBS logo is OBS's Virtual Camera: it is not a real camera, do not use it.")
    print("Then set CAMERA_IN and CAMERA_OUT in run-gate-desk.bat.")


def jpeg_base64(image, quality=70):
    ok, buf = cv2.imencode(".jpg", image, [int(cv2.IMWRITE_JPEG_QUALITY), quality])
    return base64.b64encode(buf.tobytes()).decode("ascii") if ok else None


def small(frame):
    return cv2.resize(frame, (PHOTO_W, PHOTO_H))


def put(frame, text, y, color=(255, 255, 255), scale=0.6):
    cv2.putText(frame, text, (10, y), cv2.FONT_HERSHEY_SIMPLEX, scale, (0, 0, 0), 4, cv2.LINE_AA)
    cv2.putText(frame, text, (10, y), cv2.FONT_HERSHEY_SIMPLEX, scale, color, 2, cv2.LINE_AA)


def main():
    ap = argparse.ArgumentParser(description="Gate desk: two USB cameras and one USB RFID reader.")
    ap.add_argument("--list-cameras", action="store_true", help="show which camera numbers work, then stop")
    ap.add_argument("--backend", default=os.environ.get("PARKING_BACKEND", "http://localhost:8080"))
    ap.add_argument("--camera-in", default=os.environ.get("CAMERA_IN", "1"), help="camera number (or stream address) of the IN lane")
    ap.add_argument("--camera-out", default=os.environ.get("CAMERA_OUT", "2"), help="camera number (or stream address) of the OUT lane. Use none when there is only ONE camera: it then serves the lane you pick with 1/2")
    ap.add_argument("--cameras", default=os.environ.get("CAMERAS", "auto"), choices=["auto", "one", "two"],
                    help="auto = two cameras if the OUT camera is found, otherwise one; one = a single camera for both lanes; "
                         "two = both are required. Press K in the window to switch while running.")
    ap.add_argument("--device-in", default="gate-entry")
    ap.add_argument("--device-out", default="gate-exit")
    ap.add_argument("--display-url", default=os.environ.get("DISPLAY_URL", ""),
                    help="address of the TFT screen board, for example http://192.168.0.160 (optional)")
    ap.add_argument("--queue-dir", default=os.environ.get("QUEUE_DIR", "scan-queue"),
                    help="folder where scans wait while the server cannot be reached (field test only)")
    ap.add_argument("--mode", default=CAMERA, choices=[CAMERA, RFID], help="starting mode of both lanes")
    args = ap.parse_args()

    if args.list_cameras:
        list_cameras()
        return
    key = os.environ.get("DEVICE_API_KEY", "")
    if not key:
        sys.exit("Set DEVICE_API_KEY first (the same value as on the server).")
    out_source = None if str(args.camera_out).strip().lower() in ("none", "off", "-1", "") else args.camera_out
    want = "one" if out_source is None else args.cameras
    cams = {IN: open_camera(args.camera_in)}
    if not cams[IN].isOpened():
        sys.exit("The IN camera was not found. Run with --list-cameras, and close other apps that use it.")
    single = True
    if want != "one":
        if str(args.camera_in) == str(out_source):
            if want == "two":
                sys.exit("The IN and OUT lane need two different cameras. Run with --list-cameras to see the numbers.")
            print("CAMERA_IN and CAMERA_OUT are the same camera: one-camera mode.", flush=True)
        else:
            second = open_camera(out_source)
            if second.isOpened():
                cams[OUT] = second
                single = False
            elif want == "two":
                sys.exit("The OUT camera was not found. Run with --list-cameras, and close other apps that use it.")
            else:
                second.release()
                print("Only one camera found: one-camera mode. Plug in the second one and press K to use two cameras.", flush=True)
    device = {IN: args.device_in, OUT: args.device_out}
    ocr = load_ocr()

    # Field test: know when it is on (banner) and keep scans safe while the server cannot be reached (queue).
    queue = ScanQueue(args.queue_dir)
    watcher = DeskWatcher(lambda: fetch_field_test(args.backend, key), queue,
                          lambda payload: ask_backend(args.backend, key, payload))
    watcher.start()
    if queue.count():
        print(f"{queue.count()} scan(s) from an earlier run are waiting in {args.queue_dir}; they are sent when the server answers.", flush=True)

    screen = WifiDisplay(args.display_url, key) if args.display_url else None
    mode = {IN: args.mode, OUT: args.mode}
    picked = IN
    frames = {IN: None, OUT: None}
    plate_seen = {IN: (None, 0), OUT: (None, 0)}
    last_sent = {}                      # (lane, plate) -> time it was last sent
    paused_until = {IN: 0.0, OUT: 0.0}
    answers = {IN: ("Ready", (255, 255, 255)), OUT: ("Ready", (255, 255, 255))}
    tag_typed = ""
    frame_no, turn = 0, 0

    cv2.namedWindow("Gate desk", cv2.WINDOW_NORMAL)
    cv2.resizeWindow("Gate desk", LANE_W * 2, LANE_H + STRIP_H)

    HINTS = {CAMERA: "Point the plate at the camera", RFID: "Tap the RFID card on the reader"}
    idle_at = [None]                    # when the screen goes back to its hint after an answer

    def screen_hint(lane):
        if screen:
            screen.show(mode[lane], lane, HINTS[mode[lane]])
        idle_at[0] = None

    def show(lane, ans, shown):
        ok = bool(ans.get("allowed"))
        who = ans.get("direction") or lane
        answers[lane] = (f"{'OPEN' if ok else 'KEEP CLOSED'} {shown}: {ans.get('message', '')}",
                         (80, 220, 120) if ok else (80, 80, 255))
        print(f"[{who}] {answers[lane][0]}", flush=True)
        if screen:
            screen.show(mode[lane], who if who in (IN, OUT) else lane, HINTS[mode[lane]],
                        f"{'OPEN' if ok else 'KEEP CLOSED'} {shown}: {ans.get('message', '')}", ok)
        idle_at[0] = (time.time() + PAUSE_AFTER_ANSWER + 4.0, lane)

    def submit(payload):
        """Asks the server. In the field test a scan that cannot be sent is saved and uploaded later, never lost."""
        if not (watcher.field_test and watcher.reachable is False):
            ans = ask_backend(args.backend, key, payload)
            if ans.get("reason") != "BACKEND_DOWN" or not watcher.field_test:
                return ans
        queue.add(payload)
        return {"allowed": True, "reason": "QUEUED", "direction": payload.get("direction"),
                "identifier": payload.get("identifier") or payload.get("rfidTag"),
                "message": f"Saved offline, {queue.count()} waiting to upload"}

    def status_strip():
        strip = np.zeros((STRIP_H, LANE_W * 2, 3), np.uint8)
        waiting = queue.count()
        if watcher.field_test:
            text = "FIELD TEST ON: scans are only recorded, nothing is checked"
            if watcher.reachable is False:
                text += "  |  SERVER NOT REACHABLE, saving scans here"
            strip[:] = (0, 190, 255)
            color = (0, 0, 0)
        elif watcher.reachable is False:
            text = "SERVER NOT REACHABLE: use the manual gate"
            strip[:] = (40, 40, 200)
            color = (255, 255, 255)
        else:
            text, color = "", (255, 255, 255)
            strip[:] = (45, 45, 45)
        if waiting:
            text += f"  |  {waiting} scan(s) waiting to upload"
        if text:
            cv2.putText(strip, text.strip(" |"), (10, 23), cv2.FONT_HERSHEY_SIMPLEX, 0.6, color, 2, cv2.LINE_AA)
        return strip

    def send_plate(lane, plate):
        photo = jpeg_base64(frames[lane]) if frames[lane] is not None else None
        ans = submit(build_gate_payload(device[lane], lane, plate, "", photo))
        show(lane, ans, ans.get("identifier") or plate)
        paused_until[lane] = time.time() + PAUSE_AFTER_ANSWER

    def send_tag(tag):
        # One photo with both lanes side by side: the server decides in or out, so the picture shows both gates (the server then keeps only the lane it chose).
        if single:      # one camera only: its picture is the photo, nothing to crop
            photo = jpeg_base64(small(frames[IN])) if frames[IN] is not None else None
            layout = None
        else:
            both = [small(f) if f is not None else np.zeros((PHOTO_H, PHOTO_W, 3), np.uint8) for f in (frames[IN], frames[OUT])]
            photo = jpeg_base64(np.hstack(both))
            layout = "BOTH"
        ans = submit(build_gate_payload(device[IN], None, "", tag, photo, layout))
        lane = ans.get("direction") if ans.get("direction") in (IN, OUT) else picked
        show(lane, ans, ans.get("identifier") or tag)
        paused_until[lane] = time.time() + PAUSE_AFTER_ANSWER

    if single:
        print("ONE camera: it serves the lane you pick (I = IN, O = OUT). Plates read are sent with that lane's direction.", flush=True)
    print("Gate desk. I/O = pick lane (1/2 too, unless a lane is in RFID mode), M = switch the lane's mode, K = one/two cameras, Q = quit.", flush=True)
    screen_hint(picked)
    while True:
        for lane, cam in cams.items():
            ok, frame = cam.read()
            if ok:
                frames[lane] = frame
            elif getattr(cam, "drop_stale", False):
                frames[lane] = None
        if single:
            frames[OUT] = frames[IN]        # the one camera is used for whichever lane is picked
        frame_no += 1
        now = time.time()

        # OCR is the slow part, so the two lanes take turns (a lane in RFID mode is skipped).
        if frame_no % READ_EVERY_N_FRAMES == 0:
            turn += 1
            lane = picked if single else (IN if turn % 2 else OUT)
            if mode[lane] == CAMERA and frames[lane] is not None and now >= paused_until[lane]:
                plate = pick_plate(ocr(frames[lane]))
                seen, count = plate_seen[lane]
                plate_seen[lane] = (plate, count + 1) if plate and plate == seen else (plate, 1 if plate else 0)
                if plate_seen[lane][1] >= 2:        # the same plate in two reads in a row
                    plate_seen[lane] = (None, 0)
                    if now - last_sent.get((lane, plate), float("-inf")) >= SAME_PLATE_COOLDOWN:
                        last_sent[(lane, plate)] = now
                        send_plate(lane, plate)

        if idle_at[0] and now >= idle_at[0][0]:      # an answer stays on the screen a few seconds, then the hint returns
            screen_hint(idle_at[0][1])

        views = []
        for lane in (IN, OUT):
            shown_frame = None if (single and lane != picked) else frames[lane]
            view = cv2.resize(shown_frame, (LANE_W, LANE_H)) if shown_frame is not None else np.zeros((LANE_H, LANE_W, 3), np.uint8)
            mark = ">" if lane == picked else " "
            put(view, f"{mark} {lane} LANE   MODE: {mode[lane]}   {'1 CAM' if single else '2 CAM'}", 26, (255, 255, 0), 0.7)
            put(view, ("One camera: press " + ("I" if lane == IN else "O") + " to use it here") if (single and lane != picked) else HINTS[mode[lane]], 54, (210, 210, 210))
            put(view, answers[lane][0][:60], LANE_H - 14, answers[lane][1])
            views.append(view)
        cv2.imshow("Gate desk", np.vstack([status_strip(), np.hstack(views)]))

        k = cv2.waitKey(1) & 0xFF
        if k in (KEY_Q, KEY_ESC):
            break
        lane_keys = {KEY_LANE_IN: IN, KEY_LANE_OUT: OUT}
        if RFID not in mode.values():          # while a lane waits for a card, 1 and 2 belong to the card number
            lane_keys.update({KEY_1: IN, KEY_2: OUT})
        if k in lane_keys:
            picked = lane_keys[k]
            screen_hint(picked)
        elif k == KEY_CAMERAS:
            if single:
                second = open_camera(out_source) if out_source is not None and str(out_source) != str(args.camera_in) else None
                if second is not None and second.isOpened():
                    cams[OUT] = second
                    frames[OUT] = None
                    single = False
                    print("Two cameras: IN and OUT lanes each have their own camera.", flush=True)
                else:
                    if second is not None:
                        second.release()
                    answers[picked] = ("Second camera not found (check CAMERA_OUT)", (80, 80, 255))
            else:
                cams.pop(OUT).release()
                single = True
                print("One camera: it serves the lane you pick.", flush=True)
        elif k == KEY_M:
            mode[picked] = RFID if mode[picked] == CAMERA else CAMERA
            tag_typed = ""
            print(f"{picked} lane mode: {mode[picked]}", flush=True)
            screen_hint(picked)
        elif k in ENTER_KEYS:
            if RFID in mode.values():
                tag = normalize_tag(tag_typed)
                tag_typed = ""
                if tag is None:
                    answers[picked] = ("That is not an RFID tag. Tap the card again.", (80, 80, 255))
                elif tag:
                    send_tag(tag)
        elif RFID in mode.values() and (48 <= k <= 57 or 65 <= k <= 70 or 97 <= k <= 102):
            tag_typed += chr(k).upper()             # the reader types 0-9 and A-F

    watcher.stop()
    if queue.count():
        print(f"{queue.count()} scan(s) are still waiting in {args.queue_dir}. They are sent the next time the gate desk runs with the server reachable.", flush=True)
    if screen:
        screen.close()
    for cam in cams.values():
        cam.release()
    cv2.destroyAllWindows()


if __name__ == "__main__":
    main()
