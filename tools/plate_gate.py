"""
Gate reader service (runs on the gate laptop).

The ESP32-S3 camera board at each lane reads the driver's RFID tag, takes a picture and sends both here over Wi-Fi.
This program reads the plate from the picture (OCR), asks the backend whether the vehicle may pass (the plate and the
tag are checked together), and answers the board with open or closed. The backend makes every decision.

Run (the backend must be running):
    python tools/plate_gate.py                         listen on port 8090
    python tools/plate_gate.py --port 8091 --backend http://192.168.1.20:8080

Try it without any hardware (reads one picture, asks the backend, prints the answer):
    python tools/plate_gate.py --test-image car.jpg --rfid 04A3B2C1 --direction IN
    python tools/plate_gate.py --test-image car.jpg --plate ABC1234 --rfid 04A3B2C1    skip the OCR, use this plate

What the board sends (HTTP, to this laptop):
    POST /read        body = the JPEG picture
                      headers: X-Direction: IN | OUT      X-Device-Id: gate-entry      X-Rfid: 04A3B2C1 (empty if none)
                               X-Reader-Token: <READER_TOKEN>  (only checked when READER_TOKEN is set on the laptop)
                      answer:  {"allowed": true, "message": "Entry recorded...", "plate": "ABC1234", "reason": "..."}
    POST /heartbeat   headers: X-Device-Id, X-Reader-Token     (the board's "I am alive"; passed on to the backend)
    GET  /health      answer {"ok": true}

The device key must equal DEVICE_API_KEY on the backend. Put it in the DEVICE_API_KEY environment variable,
or the program asks for it when it starts. READER_TOKEN is an optional second secret shared with the boards.
"""
import argparse
import hmac
import json
import os
import re
import sys
import threading
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from plate_logic import board_answer, build_gate_payload, clean, normalize_tag, pick_plate

MAX_IMAGE_BYTES = 3 * 1024 * 1024
DEVICE_ID_PATTERN = re.compile(r"^[A-Za-z0-9._-]{1,40}$")
DIRECTIONS = ("IN", "OUT")


class RequestError(Exception):
    """The board's request was wrong (bad direction, bad tag...). Becomes an HTTP 400 with this message."""


def post_backend(backend, key, path, payload):
    body = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        backend.rstrip("/") + path, data=body, method="POST",
        headers={"Content-Type": "application/json", "X-Device-Key": key})
    with urllib.request.urlopen(req, timeout=8) as resp:
        return json.loads(resp.read().decode("utf-8"))


def ask_backend(backend, key, payload):
    """POST /api/device/gate. A refusal is a normal answer; only network or key problems become a made-up refusal."""
    try:
        return post_backend(backend, key, "/api/device/gate", payload)
    except urllib.error.HTTPError as e:      # must come before URLError (it is a subclass)
        return {"allowed": False, "reason": "SERVER_ERROR",
                "message": f"Server refused the request ({e.code}). Check the device key."}
    except (urllib.error.URLError, TimeoutError, OSError):
        return {"allowed": False, "reason": "BACKEND_DOWN", "message": "Backend not reachable. Use the manual gate."}


def handle_read(image, direction, device_id, tag_text, ocr, send, plate_override=None):
    """
    One tap at the gate. `image` is the JPEG (bytes), `ocr(image)` returns what easyocr's readtext returns,
    `send(payload)` asks the backend. Returns the answer for the board.
    """
    direction = (direction or "").strip().upper()
    if direction not in DIRECTIONS:
        raise RequestError("X-Direction must be IN or OUT.")
    if not DEVICE_ID_PATTERN.match(device_id or ""):
        raise RequestError("X-Device-Id may contain letters, numbers, dot, underscore and dash (max 40).")
    tag = normalize_tag(tag_text)
    if tag is None:
        raise RequestError("X-Rfid is not a valid tag (hex letters and digits only).")

    plate = clean(plate_override) if plate_override else None
    if plate is None and image:
        plate = pick_plate(ocr(image))
    if not plate and not tag:
        return {"allowed": False, "reason": "NO_READ", "plate": "",
                "message": "No plate and no tag were read. Try again."}
    return board_answer(send(build_gate_payload(device_id, direction, plate, tag)), plate)


def make_handler(ocr, send, heartbeat, reader_token):
    class Handler(BaseHTTPRequestHandler):
        server_version = "GateReader"

        def log_message(self, fmt, *args):      # one clean line per read is printed by do_POST instead
            pass

        def _json(self, status, body):
            data = json.dumps(body).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def _token_ok(self):
            if not reader_token:
                return True
            given = self.headers.get("X-Reader-Token", "")
            return hmac.compare_digest(given.encode("utf-8"), reader_token.encode("utf-8"))

        def do_GET(self):
            if self.path == "/health":
                self._json(200, {"ok": True})
            else:
                self._json(404, {"message": "Not found."})

        def do_POST(self):
            if not self._token_ok():
                self._json(401, {"allowed": False, "message": "Wrong reader token."})
                return
            length = int(self.headers.get("Content-Length") or 0)
            if length > MAX_IMAGE_BYTES:
                self._json(413, {"allowed": False, "message": "The picture is too large."})
                return
            body = self.rfile.read(length) if length else b""
            device_id = self.headers.get("X-Device-Id", "")
            try:
                if self.path == "/heartbeat":
                    if not DEVICE_ID_PATTERN.match(device_id):
                        raise RequestError("X-Device-Id is missing or not valid.")
                    heartbeat(device_id)
                    self._json(200, {"ok": True})
                elif self.path == "/read":
                    if not body:
                        raise RequestError("The picture is missing (send the JPEG as the request body).")
                    answer = handle_read(body, self.headers.get("X-Direction"), device_id,
                                         self.headers.get("X-Rfid", ""), ocr, send)
                    print(f"[{device_id}] plate={answer['plate'] or '-'} tag={self.headers.get('X-Rfid', '') or '-'} | "
                          f"{'ALLOWED' if answer['allowed'] else 'REFUSED'} | {answer['message']}", flush=True)
                    self._json(200, answer)
                else:
                    self._json(404, {"message": "Not found."})
            except RequestError as e:
                self._json(400, {"allowed": False, "message": str(e)})
            except Exception as e:               # a bad picture must not stop the reader
                print(f"[{device_id}] reading failed: {e}", flush=True)
                self._json(500, {"allowed": False, "message": "The reader could not process the picture."})

    return Handler


def load_ocr():
    import easyocr
    print("Loading the plate reader (the first run downloads its model)...", flush=True)
    reader = easyocr.Reader(["en"], gpu=False)
    lock = threading.Lock()                      # one picture at a time: the model is shared by both lanes

    def ocr(image):
        with lock:
            return reader.readtext(image)        # easyocr accepts the JPEG bytes directly
    return ocr


def main():
    parser = argparse.ArgumentParser(description="Gate reader service for the ESP32-S3 camera boards")
    parser.add_argument("--backend", default=os.environ.get("PARKING_BACKEND", "http://localhost:8080"))
    parser.add_argument("--port", type=int, default=8090, help="port the boards send their pictures to (default 8090)")
    parser.add_argument("--test-image", metavar="FILE", help="try one picture without a board, print the answer and exit")
    parser.add_argument("--rfid", default="", help="with --test-image: the RFID tag to send, for example 04A3B2C1")
    parser.add_argument("--direction", default="IN", help="with --test-image: IN or OUT")
    parser.add_argument("--device-id", default="gate-test", help="with --test-image: the device name")
    parser.add_argument("--plate", help="with --test-image: use this plate and skip the OCR")
    args = parser.parse_args()

    key = os.environ.get("DEVICE_API_KEY") or input("Device key (DEVICE_API_KEY of the backend): ").strip()
    if not key:
        sys.exit("A device key is needed.")
    send = lambda payload: ask_backend(args.backend, key, payload)

    if args.test_image:
        with open(args.test_image, "rb") as f:
            image = f.read()
        ocr = (lambda _image: []) if args.plate else load_ocr()
        try:
            answer = handle_read(image, args.direction, args.device_id, args.rfid, ocr, send, plate_override=args.plate)
        except RequestError as e:
            sys.exit(str(e))
        print(json.dumps(answer, indent=2))
        return

    def heartbeat(device_id):
        try:
            post_backend(args.backend, key, "/api/device/heartbeat", {"deviceId": device_id})
        except Exception:
            pass

    token = os.environ.get("READER_TOKEN", "")
    server = ThreadingHTTPServer(("0.0.0.0", args.port), make_handler(load_ocr(), send, heartbeat, token))
    print(f"Ready. Boards send their pictures to http://<this laptop's address>:{args.port}/read"
          + ("" if token else "   (no READER_TOKEN set: anyone on the Wi-Fi can send pictures)"), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print()


if __name__ == "__main__":
    main()
