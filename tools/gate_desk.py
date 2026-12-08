"""
Gate desk: a laptop with a webcam and a USB RFID reader, with two modes you switch between.

  CAMERA  the camera reads the plate (OCR) and the plate is sent to the backend.
  RFID    the USB reader types the tag's number and then Enter; that tag is sent.

Keys in the Gate desk window:
  M       switch CAMERA / RFID
  I       switch IN / OUT
  Q, Esc  quit

The backend decides every entry. The RFID tag is only used in RFID mode. In camera mode the plate is used.

Run (the backend must be running, and DEVICE_API_KEY must equal the server's key):
    set DEVICE_API_KEY=GateKey2026Mabini
    python tools\\gate_desk.py --backend http://192.168.0.151:8080 --camera 0
"""
import argparse
import os
import sys
import time

import cv2

from plate_gate import ask_backend, load_ocr
from plate_logic import build_gate_payload, normalize_tag, pick_plate

CAMERA, RFID = "CAMERA", "RFID"
PAUSE_AFTER_ANSWER = 4.0        # seconds to show an answer before the next read
READ_EVERY_N_FRAMES = 8         # OCR is slow; read a frame every few frames
KEY_M, KEY_I, KEY_Q, KEY_ESC = ord("m"), ord("i"), ord("q"), 27
ENTER_KEYS = (13, 10)           # most readers send Enter as CR; some as LF


def draw(frame, lines):
    y = 30
    for text, color in lines:
        cv2.putText(frame, text, (12, y), cv2.FONT_HERSHEY_SIMPLEX, 0.7, color, 2, cv2.LINE_AA)
        y += 30


def main():
    ap = argparse.ArgumentParser(description="Gate desk: camera or RFID, switch with M.")
    ap.add_argument("--backend", default=os.environ.get("PARKING_BACKEND", "http://localhost:8080"))
    ap.add_argument("--camera", default="0", help="camera number (0 = the laptop camera) or a stream address")
    ap.add_argument("--device-id", default="gate-entry")
    ap.add_argument("--direction", default="IN", choices=["IN", "OUT"])
    ap.add_argument("--mode", default=CAMERA, choices=[CAMERA, RFID], help="starting mode")
    args = ap.parse_args()

    key = os.environ.get("DEVICE_API_KEY", "")
    if not key:
        sys.exit("Set DEVICE_API_KEY first (the same value as on the server).")

    source = int(args.camera) if args.camera.isdigit() else args.camera
    cam = cv2.VideoCapture(source)
    if not cam.isOpened():
        sys.exit(f"Camera {args.camera} not found. Close other apps that use it.")
    # Ask for a clear 720p picture (the camera uses its best size it supports).
    cam.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
    cam.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
    cv2.namedWindow("Gate desk", cv2.WINDOW_NORMAL)
    cv2.resizeWindow("Gate desk", 1280, 720)
    ocr = load_ocr()

    mode, direction = args.mode, args.direction
    tag_typed = ""                 # digits the RFID reader has typed so far
    plate_seen, plate_count = None, 0
    frame_no = 0
    answer = ("Ready", (255, 255, 255))
    paused_until = 0.0

    def send(plate="", tag=""):
        nonlocal answer, paused_until
        ans = ask_backend(args.backend, key, build_gate_payload(args.device_id, direction, plate, tag))
        ok = bool(ans.get("allowed"))
        shown = ans.get("identifier") or plate or tag
        answer = (f"{'OPEN' if ok else 'KEEP CLOSED'} {shown}: {ans.get('message', '')}",
                  (80, 220, 120) if ok else (80, 80, 255))
        paused_until = time.time() + PAUSE_AFTER_ANSWER
        print(answer[0], flush=True)

    print("Gate desk. M = switch mode, I = switch IN/OUT, Q = quit.", flush=True)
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
                send(plate=plate)

        header = [(f"MODE: {mode}   DIRECTION: {direction}", (255, 255, 0)),
                  (("Point the camera at the plate" if mode == CAMERA
                    else "Tap the RFID card on the reader"), (200, 200, 200)),
                  (answer[0], answer[1])]
        draw(frame, header)
        cv2.imshow("Gate desk", frame)

        k = cv2.waitKey(1) & 0xFF
        if k in (KEY_Q, KEY_ESC):
            break
        if k == KEY_M:
            mode = RFID if mode == CAMERA else CAMERA
            tag_typed = ""
            print(f"Mode: {mode}", flush=True)
        elif k == KEY_I:
            direction = "OUT" if direction == "IN" else "IN"
            print(f"Direction: {direction}", flush=True)
        elif k in ENTER_KEYS:
            if mode == RFID:
                tag = normalize_tag(tag_typed)
                tag_typed = ""
                if tag is None:
                    answer = ("That is not an RFID tag. Tap the card again.", (80, 80, 255))
                elif tag:
                    send(tag=tag)
        elif mode == RFID and (48 <= k <= 57 or 65 <= k <= 70 or 97 <= k <= 102):
            tag_typed += chr(k).upper()     # the reader types 0-9 and A-F

    cam.release()
    cv2.destroyAllWindows()


if __name__ == "__main__":
    main()
