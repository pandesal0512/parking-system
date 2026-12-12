"""
Sends what the gate shows to the TFT screen board over Wi-Fi (see esp32/gate_display_wifi).

The screen is only a convenience for the driver. It must never slow down or stop the gate, so:
  * sending happens in a background thread, the gate loop never waits for it;
  * a screen that is off or unreachable is skipped after a short timeout, with ONE warning (and one note when it is back);
  * if several updates pile up while the board is slow, only the newest one is sent.

The message is one small JSON object:  POST <url>/show   header X-Device-Key: <the shared key>
    {"mode": "CAMERA", "direction": "IN", "hint": "Point the plate at the camera", "result": "OPEN ABC 1234: Welcome", "ok": true}
"""
import json
import threading
import urllib.error
import urllib.request


def clean(text, limit=60):
    """The board draws plain text. Control characters are removed and the text is cut so it fits the screen."""
    return "".join(ch if ch.isprintable() else " " for ch in str(text))[:limit]


def build_message(mode, direction, hint, result="", ok=True):
    return {"mode": clean(mode, 10), "direction": clean(direction, 10), "hint": clean(hint), "result": clean(result), "ok": bool(ok)}


def _http_post(url, key, body, timeout):
    request = urllib.request.Request(
        url, data=json.dumps(body).encode("utf-8"), method="POST",
        headers={"Content-Type": "application/json", "X-Device-Key": key})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        response.read()


class WifiDisplay:
    def __init__(self, base_url, key, timeout=1.0, post=_http_post, log=print):
        self.url = base_url.rstrip("/") + "/show"
        self.key = key
        self.timeout = timeout
        self._post = post
        self._log = log
        self._lock = threading.Condition()
        self._pending = None
        self._closed = False
        self._was_ok = True
        self._thread = threading.Thread(target=self._run, name="wifi-display", daemon=True)
        self._thread.start()

    def show(self, mode, direction, hint, result="", ok=True):
        """Queues the newest screen. Returns at once."""
        with self._lock:
            self._pending = build_message(mode, direction, hint, result, ok)
            self._lock.notify()

    def close(self):
        with self._lock:
            self._closed = True
            self._lock.notify()

    def _run(self):
        while True:
            with self._lock:
                while self._pending is None and not self._closed:
                    self._lock.wait()
                if self._closed:
                    return
                message, self._pending = self._pending, None
            try:
                self._post(self.url, self.key, message, self.timeout)
                if not self._was_ok:
                    self._log(f"Display {self.url} is back.")
                self._was_ok = True
            except (urllib.error.URLError, TimeoutError, OSError, ValueError) as error:
                if self._was_ok:
                    self._log(f"Display {self.url} is not reachable ({error}). The gate keeps working without it.")
                self._was_ok = False
