"""
Gate test with ONE laptop camera (for testing before the two USB cameras are here).

  CAMERA  the laptop camera reads the plate (OCR) and the plate is sent to the backend.
  RFID    the USB RFID reader types the card's number and Enter; that card is sent.

Keys in the window:
  M       switch CAMERA / RFID
  I       switch IN / OUT (camera mode only; a card is automatic)
  Q, Esc  quit

The backend decides every entry. The plate is used first; the RFID card is the backup and needs no direction:
the server decides IN or OUT. A card tapped again within 20 seconds is ignored (the cooldown).

Run (the backend must be running, and DEVICE_API_KEY must equal the server's key):
    set DEVICE_API_KEY=GateKey2026Mabini
    python tools\\gate_test_one_camera.py --backend http://localhost:8080 --camera 0 --mode CAMERA --direction IN
"""
import argparse
import base64
import os
import sys
import time

import cv2

from plate_gate import ask_backend, load_ocr
from plate_logic import DisplayLink, build_gate_payload, normalize_tag, pick_plate

CAMERA, RFID = "CAMERA", "RFID"
PAUSE_AFTER_ANSWER = 4.0      # seconds to show an answer before the next read
TAG_COOLDOWN = 20.0           # the same card is not sent again for this many seconds (it may still be on the reader)
READ_EVERY_N_FRAMES = 8       # OCR is slow, so read a frame every few frames


def snapshot_base64(frame):
    """The camera picture as a small JPEG in base64, so the server can keep it with the gate event."""
    small = cv2.resize(frame, (640, 360))
    ok, buf = cv2.imencode(".jpg", small, [cv2.IMWRITE_JPEG_QUALITY, 70])
    return base64.b64encode(buf.tobytes()).decode("ascii") if ok else None
KEY_M, KEY_I, KEY_Q, KEY_ESC = ord("m"), ord("i"), ord("q"), 27
ENTER_KEYS = (13, 10)         # most readers send Enter as CR; some as LF


def draw(frame, lines):
    y = 30
    for text, color in lines:
        cv2.putText(frame, text, (12, y), cv2.FONT_HERSHEY_SIMPLEX, 0.7, color, 2, cv2.LINE_AA)
        y += 30


def main():
    ap = argparse.ArgumentParser(description="Gate test with one laptop camera; switch CAMERA/RFID with M.")
    ap.add_argument("--backend", default=os.environ.get("PARKING_BACKEND", "http://localhost:8080"))
    ap.add_argument("--camera", default="0", help="camera number (0 = the laptop camera) or a stream address")
    ap.add_argument("--device-id", default="gate-entry")
    ap.add_argument("--direction", default="IN", choices=["IN", "OUT"])
    ap.add_argument("--mode", default=CAMERA, choices=[CAMERA, RFID], help="starting mode")
    ap.add_argument("--display", default=os.environ.get("GATE_DISPLAY", ""),
                    help="COM port of the ESP32 display, for example COM6 (optional)")
    args = ap.parse_args()

    key = os.environ.get("DEVICE_API_KEY", "")
    if not key:
        sys.exit("Set DEVICE_API_KEY first (the same value as on the server).")

    source = int(args.camera) if args.camera.isdigit() else args.camera
    cam = cv2.VideoCapture(source)
    if not cam.isOpened():
        sys.exit(f"Camera {args.camera} not found. Close other apps that use it.")
    cam.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
    cam.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
    cv2.namedWindow("Gate test", cv2.WINDOW_NORMAL)
    cv2.resizeWindow("Gate test", 1280, 720)
    ocr = load_ocr()

    mode, direction = args.mode, args.direction
    last_tag, last_tag_at = None, 0.0
    tag_typed = ""                 # digits the RFID reader has typed so far
    plate_seen, plate_count = None, 0
    frame_no = 0
    answer = ("Ready", (255, 255, 255))
    paused_until = 0.0

    screen = DisplayLink(args.display) if args.display else None

    def hint_for(m):
        return "Point the camera at the plate" if m == CAMERA else "Tap the RFID card on the reader"

    def shown_direction():
        # A card needs no direction: the server decides IN or OUT from where the card was last seen.
        return "AUTO" if mode == RFID else direction

    def show_screen(result="", ok=True):
        if screen:
            screen.show(mode, shown_direction(), hint_for(mode), result, ok)

    def send(plate="", tag="", frame=None):
        nonlocal answer, paused_until
        photo = snapshot_base64(frame) if frame is not None else None
        # In RFID mode the direction is left out, so the backend decides IN or OUT for the card.
        sent_direction = None if tag else direction
        ans = ask_backend(args.backend, key, build_gate_payload(args.device_id, sent_direction, plate, tag, photo))
        ok = bool(ans.get("allowed"))
        shown = ans.get("identifier") or plate or tag
        where = f" ({ans.get('direction')})" if ans.get("direction") else ""
        answer = (f"{'OPEN' if ok else 'KEEP CLOSED'} {shown}{where}: {ans.get('message', '')}",
                  (80, 220, 120) if ok else (80, 80, 255))
        paused_until = time.time() + PAUSE_AFTER_ANSWER
        print(answer[0], flush=True)
        show_screen(answer[0], ok)

    print("Gate test (one camera). M = switch mode, I = switch IN/OUT (camera mode), Q = quit.", flush=True)
    show_screen()
    while True:
        ok, frame = cam.read()
        if not ok:
            time.sleep(0.05)
            continue
        frame_no += 1
        now = time.time()

        if mode == CAMERA and frame_no % READ_EVERY_N_FRAMES == 0 and now >= paused_until:
            plate = pick_plate(ocr(frame))
            if plate and plate == plate_seen:
                plate_count += 1
            else:
                plate_seen, plate_count = plate, (1 if plate else 0)
            if plate_count >= 2:            # the same plate in two reads in a row
                plate_seen, plate_count = None, 0
                send(plate=plate, frame=frame)

        draw(frame, [
            (f"MODE: {mode}   DIRECTION: {shown_direction()}", (255, 255, 0)),
            (("Point the camera at the plate" if mode == CAMERA else "Tap the RFID card on the reader"),
             (200, 200, 200)),
            answer,
        ])
        cv2.imshow("Gate test", frame)

        k = cv2.waitKey(1) & 0xFF
        if k in (KEY_Q, KEY_ESC):
            break
        if k == KEY_M:
            mode = RFID if mode == CAMERA else CAMERA
            tag_typed = ""
            print(f"Mode: {mode}", flush=True)
            show_screen()
        elif k == KEY_I and mode == CAMERA:
            direction = "OUT" if direction == "IN" else "IN"
            print(f"Direction: {direction}", flush=True)
            show_screen()
        elif k in ENTER_KEYS:
            if mode == RFID:
                tag = normalize_tag(tag_typed)
                tag_typed = ""
                if tag is None:
                    answer = ("That is not an RFID tag. Tap the card again.", (80, 80, 255))
                elif tag and tag == last_tag and now - last_tag_at < TAG_COOLDOWN:
                    answer = (f"Card {tag} was just read. Wait a moment before tapping it again.", (255, 200, 80))
                elif tag:
                    last_tag, last_tag_at = tag, now
                    send(tag=tag, frame=frame)
        elif mode == RFID and (48 <= k <= 57 or 65 <= k <= 70 or 97 <= k <= 102):
            tag_typed += chr(k).upper()     # the reader types 0-9 and A-F

    cam.release()
    if screen:
        screen.close()
    cv2.destroyAllWindows()


if __name__ == "__main__":
    main()
