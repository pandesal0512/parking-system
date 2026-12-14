"""
The gate desk's offline memory for the FIELD TEST.

While the field test is ON and the server cannot be reached (the network dropped, the server computer restarted),
the gate desk must not lose scans. Each scan is saved as a small file in the queue folder, with the time it was really
read and a unique id. A background thread sends the files, oldest first, as soon as the server answers again. The server
records the scan with its ORIGINAL time and ignores an id it already has, so a retry never records a scan twice.

Outside the field test nothing is queued: a late "allowed" at a barrier is useless, so the gate desk then shows
"Backend not reachable. Use the manual gate." as before. If the field test was switched off while scans waited,
the server drops them (reason FIELD_TEST_OFF) and the files are deleted.
"""
import json
import os
import threading
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime

DOWN_REASONS = ("BACKEND_DOWN", "SERVER_ERROR")    # the scan was NOT recorded: keep the file, try again later
MAX_ATTEMPTS = 20                                   # a file the server keeps refusing is set aside, not retried forever


class ScanQueue:
    def __init__(self, folder):
        self.folder = folder
        self.failed = os.path.join(folder, "failed")
        os.makedirs(self.failed, exist_ok=True)
        self._lock = threading.Lock()

    def add(self, payload, when=None):
        """Saves one scan. Returns its id. `when` is a datetime (default: now, the gate computer's clock)."""
        scan_id = "desk-" + uuid.uuid4().hex[:20]
        saved = dict(payload)
        saved["scannedAt"] = (when or datetime.now()).replace(microsecond=0).isoformat()
        saved["clientScanId"] = scan_id
        name = f"{time.time_ns()}-{scan_id}.json"
        tmp = os.path.join(self.folder, name + ".tmp")
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"attempts": 0, "payload": saved}, f)
        os.replace(tmp, os.path.join(self.folder, name))      # a half-written file is never picked up
        return scan_id

    def pending(self):
        return sorted(n for n in os.listdir(self.folder) if n.endswith(".json"))

    def count(self):
        return len(self.pending())

    def flush(self, send, limit=20):
        """
        Sends waiting scans, oldest first. send(payload) returns the server's answer (a dict with "reason").
        Stops at the first sign that the server is not reachable. Returns how many were sent.
        """
        sent = 0
        for name in self.pending()[:limit]:
            path = os.path.join(self.folder, name)
            try:
                with open(path, encoding="utf-8") as f:
                    item = json.load(f)
            except (OSError, ValueError):
                self._set_aside(path, name)
                continue
            answer = send(item["payload"])
            if answer.get("reason") in DOWN_REASONS:
                item["attempts"] = item.get("attempts", 0) + 1
                if item["attempts"] >= MAX_ATTEMPTS and answer.get("reason") == "SERVER_ERROR":
                    self._set_aside(path, name)
                else:
                    with open(path, "w", encoding="utf-8") as f:
                        json.dump(item, f)
                return sent
            os.remove(path)          # recorded, already recorded, or dropped because the field test is off
            sent += 1
        return sent

    def _set_aside(self, path, name):
        os.replace(path, os.path.join(self.failed, name))


def fetch_field_test(backend, key, timeout=3):
    """True / False = the field test is on / off. None = the server could not be asked."""
    request = urllib.request.Request(backend.rstrip("/") + "/api/device/field-test", method="GET",
                                     headers={"X-Device-Key": key})
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return bool(json.loads(response.read().decode("utf-8")).get("on"))
    except (urllib.error.URLError, TimeoutError, OSError, ValueError):
        return None


class DeskWatcher(threading.Thread):
    """
    Background thread. Every few seconds it asks the server whether the field test is on, and when the server is
    reachable it sends the queued scans. The gate loop only reads the attributes, it never waits for the network.
      field_test   True / False / None (None = not known yet)
      reachable    True / False / None
    """

    def __init__(self, check, queue, send, every=3.0):
        super().__init__(daemon=True)
        self.check, self.queue, self.send, self.every = check, queue, send, every
        self.field_test = None
        self.reachable = None
        self.uploaded = 0
        self._halt = threading.Event()

    def run(self):
        while not self._halt.is_set():
            self.step()
            self._halt.wait(self.every)

    def step(self):
        state = self.check()
        self.reachable = state is not None
        if state is not None:
            self.field_test = state
            if self.queue.count():
                self.uploaded += self.queue.flush(self.send)

    def stop(self):
        self._halt.set()
