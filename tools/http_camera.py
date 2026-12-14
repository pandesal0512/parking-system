"""
A camera that is a web address returning ONE JPEG per request (the ESP32 gateway's /api/v1/camera/live).

It looks like an OpenCV camera to the gate desk (isOpened, read, set, release), so the lanes work the same as with a USB
camera. A background thread fetches the newest picture a few times a second; read() never waits for the network.
If the gateway is off or has no frame yet, read() answers "no picture" and the lane stays black until one arrives.

Use it in run-gate-desk.bat with the prefix  still:
    set CAMERA_IN=still:http://192.168.1.14/api/v1/camera/live
(An address WITHOUT the prefix is opened by OpenCV as a continuous MJPEG stream instead.)
Optional: set CAMERA_KEY if the address needs an X-API-Key header and CAMERA_ID for its X-Device-ID.
"""
import threading
import time
import urllib.error
import urllib.request

import cv2
import numpy as np

PREFIX = "still:"


def is_still_source(source):
    return str(source).strip().lower().startswith(PREFIX)


class HttpStillCamera:
    drop_stale = True      # the gate desk forgets the last picture when none arrives (no reading of a frozen frame)

    def __init__(self, source, interval=0.1, timeout=3.0, api_key="", device_id="", max_age=2.0):
        self.url = str(source).strip()[len(PREFIX):]
        self.interval, self.timeout, self.max_age = interval, timeout, max_age
        self.headers = {}
        if api_key:
            self.headers["X-API-Key"] = api_key
        if device_id:
            self.headers["X-Device-ID"] = device_id
        self._lock = threading.Lock()
        self._frame = None
        self._frame_at = 0.0
        self.last_error = "waiting for the first picture"
        self._halt = threading.Event()
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._thread.start()

    def isOpened(self):
        return True        # the gateway may start later than the gate desk: the lane just stays black until a picture comes

    def set(self, *args):
        return False       # the picture size is decided by the camera board

    def read(self):
        with self._lock:
            # A frozen picture must not be read again and again (the same car would be logged twice):
            # after max_age seconds without news from the gateway there is simply no picture.
            if self._frame is None or time.time() - self._frame_at > self.max_age:
                return False, None
            return True, self._frame.copy()

    def release(self):
        self._halt.set()

    def fetch_once(self):
        request = urllib.request.Request(self.url, headers=self.headers)
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                data = response.read()
        except urllib.error.HTTPError as e:
            self.last_error = "waiting for a camera picture" if e.code == 404 else f"gateway answered {e.code}"
            return False
        except (urllib.error.URLError, TimeoutError, OSError) as e:
            self.last_error = f"gateway not reachable ({e})"
            return False
        # a picture that was cut off halfway must never reach the plate reader
        if len(data) < 4 or data[:2] != b"\xff\xd8" or data[-2:] != b"\xff\xd9":
            self.last_error = "the gateway sent a damaged picture"
            return False
        frame = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR)
        if frame is None:
            self.last_error = "the picture could not be decoded"
            return False
        with self._lock:
            self._frame = frame
            self._frame_at = time.time()
        self.last_error = None
        return True

    def _run(self):
        while not self._halt.is_set():
            self.fetch_once()
            self._halt.wait(self.interval)
