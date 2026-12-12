"""
A pretend screen board, to test the gate desk BEFORE the ESP32 and the TFT are ready.

It listens like the real board (POST /show with the X-Device-Key header), prints every update, and draws what the
TFT would show (320x240) into a picture file you can open, so the team can check the layout without hardware.

    set DEVICE_API_KEY=GateKey2026Mabini
    python tools\\fake_display.py                      (listens on port 8099, writes fake_display_screen.png)
    python tools\\gate_desk.py ... --display-url http://localhost:8099

Options:  --port 8099   --png fake_display_screen.png   --delay 2.5 (answer slowly, to test that the gate does not wait)
"""
import argparse
import json
import os
import time
from http.server import BaseHTTPRequestHandler, HTTPServer


def draw_png(state, path):
    """What the TFT shows: mode and lane at the top, the hint in white, the result in green (OPEN) or red (KEEP CLOSED)."""
    import cv2
    import numpy as np
    img = np.zeros((240, 320, 3), np.uint8)
    font = cv2.FONT_HERSHEY_SIMPLEX
    cv2.putText(img, "MODE: " + state["mode"], (8, 26), font, 0.7, (255, 255, 0), 2)
    cv2.putText(img, "LANE: " + state["direction"], (8, 56), font, 0.7, (255, 255, 0), 2)
    cv2.line(img, (0, 66), (320, 66), (255, 255, 255), 1)
    cv2.putText(img, state["hint"][:44], (8, 96), font, 0.45, (255, 255, 255), 1)
    color = (80, 220, 120) if state["ok"] else (80, 80, 255)
    words, line, y = state["result"].split(), "", 140
    for w in words:                      # simple word wrap, about 20 characters a line
        if len(line) + len(w) + 1 > 20:
            cv2.putText(img, line, (8, y), font, 0.7, color, 2)
            line, y = w, y + 30
        else:
            line = (line + " " + w).strip()
    if line:
        cv2.putText(img, line, (8, y), font, 0.7, color, 2)
    cv2.imwrite(path, img)


def make_handler(key, png, delay, history):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def _reply(self, code, text):
            body = text.encode()
            self.send_response(code)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            self._reply(200, json.dumps(history[-1] if history else {}))

        def do_POST(self):
            if self.path != "/show":
                return self._reply(404, "not found")
            if self.headers.get("X-Device-Key") != key:
                return self._reply(401, "wrong key")
            try:
                state = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))))
                for field in ("mode", "direction", "hint", "result"):
                    assert isinstance(state[field], str)
                state["ok"] = bool(state["ok"])
            except (ValueError, KeyError, AssertionError):
                return self._reply(400, "bad message")
            time.sleep(delay)
            history.append(state)
            print(f"SCREEN  {state['mode']:6} {state['direction']:3} | {state['hint']} | "
                  f"{'OK ' if state['ok'] else 'NO '}{state['result']}", flush=True)
            if png:
                try:
                    draw_png(state, png)
                except ImportError:
                    pass
            self._reply(200, "ok")
    return Handler


def main():
    ap = argparse.ArgumentParser(description="Pretend TFT screen board.")
    ap.add_argument("--port", type=int, default=8099)
    ap.add_argument("--png", default="fake_display_screen.png")
    ap.add_argument("--delay", type=float, default=0.0)
    args = ap.parse_args()
    key = os.environ.get("DEVICE_API_KEY", "")
    if not key:
        raise SystemExit("Set DEVICE_API_KEY first (the same value as the gate desk uses).")
    print(f"Fake screen on port {args.port}. The picture of the screen is {args.png}.", flush=True)
    HTTPServer(("0.0.0.0", args.port), make_handler(key, args.png, args.delay, [])).serve_forever()


if __name__ == "__main__":
    main()
