import time
import threading
"""
The thinking part of the gate reader, kept separate from the HTTP server and the OCR so it can be tested
without a camera, a board or a backend.

  pick_plate(results)   chooses the most plate-like text from what the OCR read in one picture
  normalize_tag(text)   cleans an RFID tag ("04:a3:b2:c1" -> "04A3B2C1"), or returns None when it is not a tag
  build_gate_payload()  the JSON the backend's /api/device/gate expects (plate and/or tag)
  board_answer()        the small JSON the ESP32 board gets back
"""
import re

MIN_CONFIDENCE = 0.35     # ignore text the OCR is not sure about
MIN_LENGTH = 4            # shortest and longest plate we accept (letters and digits only)
MAX_LENGTH = 10


def clean(text):
    """Uppercase letters and digits only: 'abc 1234' -> 'ABC1234'."""
    return re.sub(r"[^A-Z0-9]", "", text.upper())


def pick_plate(results, min_confidence=MIN_CONFIDENCE):
    """
    results: what easyocr's readtext() returns, a list of (box, text, confidence).
    Returns the best plate-like text, or None when nothing in the frame looks like a plate.

    A plate must have letters AND digits. Plates are often read as two pieces ('ABC' and '1234'),
    so the pieces next to each other (left to right) are tried joined as well as alone.
    """
    pieces = []
    for box, text, confidence in results:
        text = clean(text)
        if text and confidence >= min_confidence:
            left = min(point[0] for point in box)
            pieces.append((left, text, confidence))
    pieces.sort()

    candidates = []
    for i, (_, text, confidence) in enumerate(pieces):
        candidates.append((text, confidence))
        if i + 1 < len(pieces):
            nxt = pieces[i + 1]
            candidates.append((text + nxt[1], (confidence + nxt[2]) / 2))

    best, best_score = None, 0.0
    for text, confidence in candidates:
        if not MIN_LENGTH <= len(text) <= MAX_LENGTH:
            continue
        if not (any(c.isalpha() for c in text) and any(c.isdigit() for c in text)):
            continue
        score = confidence + (0.2 if 6 <= len(text) <= 7 else 0.0)
        if score > best_score:
            best, best_score = text, score
    return best


def normalize_tag(text):
    """
    An RFID tag as hex text without separators and in capitals: '04:a3:b2:c1' -> '04A3B2C1'.
    Returns '' for an empty tag (nothing was tapped) and None when the text is not a plausible tag.
    """
    text = (text or "").strip()
    if not text:
        return ""
    tag = re.sub(r"[\s:.-]", "", text).upper()
    if re.fullmatch(r"[0-9A-F]{4,20}", tag):
        return tag
    return None


def build_gate_payload(device_id, direction, plate, tag, photo=None, photo_layout=None):
    """
    The body for POST /api/device/gate. The plate, the tag and the photo are left out when there are none.
    direction None = the backend decides IN or OUT (used for an RFID card: inside means out, outside means in).
    photo is a JPEG as base64 text.
    photo_layout "BOTH" = the photo has the IN lane on the left and the OUT lane on the right; the server keeps one half.
    """
    payload = {"deviceId": device_id}
    if direction:
        payload["direction"] = direction
    if plate:
        payload["identifier"] = plate
    if tag:
        payload["rfidTag"] = tag
    if photo:
        payload["photo"] = photo
        if photo_layout:
            payload["photoLayout"] = photo_layout
    return payload


def board_answer(backend_answer, plate):
    """What the board needs: open or not, a short message for the screen, and the plate that was read."""
    allowed = bool(backend_answer.get("allowed"))
    message = backend_answer.get("message") or backend_answer.get("reason") or ""
    answer = {"allowed": allowed, "message": message, "plate": plate or ""}
    if backend_answer.get("reason"):
        answer["reason"] = backend_answer["reason"]
    return answer

class EspLink:
    """
    The USB cable to the ESP32. Sends  PLATE,<IN|OUT>,<plate>  and waits for  RESULT,<1|0>,<message>.
    `serial_port` is a pyserial Serial object (anything with write() and readline() works, so it can be tested).
    """

    def __init__(self, serial_port, wait_seconds=10.0, clock=time.monotonic):
        self.port = serial_port
        self.wait_seconds = wait_seconds
        self.clock = clock
        self.lock = threading.Lock()          # one conversation on the cable at a time

    @classmethod
    def open(cls, name):
        import serial                       # pip install pyserial
        port = serial.Serial(name, 115200, timeout=1)
        time.sleep(2)                       # the board restarts when the port opens
        return cls(port)

    def check(self, lane, plate):
        """Same job as asking the backend directly: returns {"allowed": bool, "message": str}."""
        with self.lock:
            self.port.write(("PLATE,%s,%s\n" % (lane.direction, plate)).encode("ascii", "ignore"))
            deadline = self.clock() + self.wait_seconds
            while self.clock() < deadline:
                line = self.port.readline().decode("utf-8", "ignore").strip()
                if line.startswith("RESULT,"):
                    parts = line.split(",", 2)
                    if len(parts) >= 2:
                        return {"allowed": parts[1] == "1", "message": parts[2] if len(parts) > 2 else ""}
        return {"allowed": False, "message": "The board did not answer. Use the manual gate."}

    def send_list(self, plates, pause=0.02):
        """Gives the board the list of plates allowed in (see plate_sync.py). `pause` keeps a small board's buffer from filling."""
        with self.lock:
            for line in list_lines(plates):
                self.port.write((line + "\n").encode("ascii", "ignore"))
                if pause:
                    time.sleep(pause)


class DisplayLink:
    """Sends the gate's screen to the ESP32 display, one line per change, over USB (see esp32/gate_display)."""

    def __init__(self, port, baud=115200):
        import serial  # only needed when a display is used
        self.port = port
        self.ser = serial.Serial(port, baud, timeout=1)
        time.sleep(2)  # the board resets when its USB port is opened

    @staticmethod
    def format_line(mode, direction, hint, result, ok):
        def clean(text):
            return str(text).replace("|", "/").replace("\r", " ").replace("\n", " ")[:60]
        return f"{clean(mode)}|{clean(direction)}|{clean(hint)}|{clean(result)}|{1 if ok else 0}\n"

    def show(self, mode, direction, hint, result="", ok=True):
        line = self.format_line(mode, direction, hint, result, ok)
        self.ser.write(line.encode("utf-8"))
        # Printed on the laptop so you can see the data leaving for the board.
        print(f"Sent to display {self.port}: {line.strip()}", flush=True)

    def close(self):
        self.ser.close()
