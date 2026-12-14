import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import cv2
import numpy as np

from http_camera import HttpStillCamera, is_still_source


def jpeg_bytes(shade):
    ok, buf = cv2.imencode(".jpg", np.full((240, 320, 3), shade, np.uint8))
    return buf.tobytes()


class Fake(BaseHTTPRequestHandler):
    mode = "ok"
    seen = []

    def log_message(self, *a):
        pass

    def do_GET(self):
        Fake.seen.append(dict(self.headers))
        if Fake.mode == "404":
            self.send_response(404); self.end_headers(); return
        body = jpeg_bytes(90)
        if Fake.mode == "cut":
            body = body[:-40]
        self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers()
        self.wfile.write(body)


class HttpStillCameraTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Fake)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.url = "still:http://127.0.0.1:%d/api/v1/camera/live" % cls.server.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()

    def setUp(self):
        Fake.mode, Fake.seen = "ok", []

    def wait_for(self, cam, ok=True, seconds=2.0):
        end = time.time() + seconds
        while time.time() < end:
            if cam.read()[0] == ok:
                return True
            time.sleep(0.02)
        return False

    def test_prefix(self):
        self.assertTrue(is_still_source("still:http://x/live"))
        self.assertFalse(is_still_source("http://x/stream"))
        self.assertFalse(is_still_source("1"))

    def test_reads_a_frame_like_a_camera(self):
        cam = HttpStillCamera(self.url, interval=0.02)
        self.assertTrue(cam.isOpened())
        self.assertTrue(self.wait_for(cam))
        ok, frame = cam.read()
        self.assertEqual(frame.shape, (240, 320, 3))
        cam.release()

    def test_no_picture_yet_is_not_an_error(self):
        Fake.mode = "404"
        cam = HttpStillCamera(self.url, interval=0.02)
        time.sleep(0.2)
        self.assertEqual(cam.read(), (False, None))
        self.assertIn("waiting", cam.last_error)
        cam.release()

    def test_a_cut_off_picture_is_rejected(self):
        Fake.mode = "cut"
        cam = HttpStillCamera(self.url, interval=0.02)
        time.sleep(0.2)
        self.assertFalse(cam.read()[0])
        self.assertIn("damaged", cam.last_error)
        cam.release()

    def test_gateway_off_keeps_the_gate_desk_alive(self):
        cam = HttpStillCamera("still:http://127.0.0.1:9/live", interval=0.02, timeout=0.5)
        time.sleep(0.3)
        self.assertTrue(cam.isOpened())
        self.assertFalse(cam.read()[0])
        self.assertIn("not reachable", cam.last_error)
        cam.release()

    def test_key_headers_are_sent_when_set(self):
        cam = HttpStillCamera(self.url, interval=0.02, api_key="k1", device_id="CAMERA-01")
        self.assertTrue(self.wait_for(cam))
        cam.release()
        seen = {k.lower(): v for k, v in Fake.seen[0].items()}
        self.assertEqual(seen.get("x-api-key"), "k1")
        self.assertEqual(seen.get("x-device-id"), "CAMERA-01")

    def test_a_frozen_picture_is_not_served_for_ever(self):
        cam = HttpStillCamera(self.url, interval=0.02, max_age=0.3)
        self.assertTrue(self.wait_for(cam))
        Fake.mode = "404"
        time.sleep(0.1)
        self.assertTrue(cam.read()[0])      # a short drop keeps the last picture, so the lane does not flicker
        time.sleep(0.5)
        self.assertFalse(cam.read()[0])     # a long drop: no picture, so the same car is not read twice
        cam.release()


if __name__ == "__main__":
    unittest.main()
