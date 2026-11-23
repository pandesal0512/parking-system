"""
Gate reader: camera + OCR, then ask the backend whether the vehicle may enter.

SPACE = read the plate in view and check it with the backend
I     = switch direction IN / OUT
Q     = quit

The backend must be running, and DEVICE_KEY below must equal DEVICE_API_KEY on the backend.
"""
import json
import time
import urllib.error
import urllib.request

import cv2
import easyocr

BACKEND = "http://localhost:8080"
DEVICE_KEY = "gT4rW9xK2mP7vN5qL8sH3zB6dF1yU0cA"   # same value as DEVICE_API_KEY on the backend
DEVICE_ID = "gate-entry"
direction = "IN"


def post(path, payload):
    body = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        BACKEND + path, data=body, method="POST",
        headers={"Content-Type": "application/json", "X-Device-Key": DEVICE_KEY})
    with urllib.request.urlopen(req, timeout=5) as resp:
        return json.loads(resp.read().decode("utf-8"))


def check_plate(plate):
    try:
        return post("/api/device/gate",
                    {"deviceId": DEVICE_ID, "identifier": plate, "direction": direction})
    except urllib.error.HTTPError as e:   # must come before URLError (it is a subclass)
        return {"allowed": False, "message": f"Server refused the request ({e.code}). Check DEVICE_KEY."}
    except (urllib.error.URLError, TimeoutError):
        return {"allowed": False, "message": "Backend not reachable. Use the manual gate."}


def heartbeat():
    try:
        post("/api/device/heartbeat", {"deviceId": DEVICE_ID})
    except Exception:
        pass   # the heartbeat is only for the dashboard's Online light


def draw_lines(image, lines):
    y = 50
    for text, color in lines:
        cv2.putText(image, text, (20, y), cv2.FONT_HERSHEY_SIMPLEX, 1.0, color, 3)
        y += 45


reader = easyocr.Reader(["en"], gpu=False)
cam = cv2.VideoCapture(0, cv2.CAP_DSHOW)
cam.set(cv2.CAP_PROP_FRAME_WIDTH, 1280)
cam.set(cv2.CAP_PROP_FRAME_HEIGHT, 720)
if not cam.isOpened():
    raise SystemExit("Camera not found. Close other apps that use it and try again.")

plate_text = ""
decision = ""
decision_color = (255, 255, 255)
last_beat = 0.0

while True:
    ok, frame = cam.read()
    if not ok:
        break

    if time.time() - last_beat > 10:
        heartbeat()
        last_beat = time.time()

    display = frame.copy()                  # overlay goes on the copy, not the frame OCR reads
    draw_lines(display, [
        (f"Direction: {direction}   (I = change)", (255, 255, 255)),
        (f"Plate: {plate_text or '-'}", (255, 255, 0)),
        (decision, decision_color),
        ("SPACE = check plate   Q = quit", (255, 255, 255)),
    ])
    cv2.imshow("Gate reader", display)

    key = cv2.waitKey(1) & 0xFF
    if key == ord("q"):
        break
    if key == ord("i"):
        direction = "OUT" if direction == "IN" else "IN"
    if key == ord(" "):
        results = reader.readtext(frame)    # clean frame, without the overlay
        plate_text = " ".join(r[1] for r in results).strip()
        if not plate_text:
            decision, decision_color = "No plate read. Try again.", (0, 0, 255)
            print("No plate read.")
            continue

        answer = check_plate(plate_text)
        allowed = answer.get("allowed", False)
        message = answer.get("message") or answer.get("reason") or ""
        decision = ("OPEN BARRIER - " if allowed else "KEEP CLOSED - ") + message
        decision_color = (0, 255, 0) if allowed else (0, 0, 255)
        print(f"Read: {plate_text} | {direction} | {'ALLOWED' if allowed else 'REFUSED'} | {message}")

cam.release()
cv2.destroyAllWindows()
