"""Tests for display_link.py, using the same fake screen board that people run by hand. Run: python tools\\test_display_link.py"""
import json
import threading
import time
import unittest
import urllib.request
from http.server import HTTPServer

import display_link
import fake_display

KEY = "test-key"


def start_fake(delay=0.0):
    history = []
    server = HTTPServer(("127.0.0.1", 0), fake_display.make_handler(KEY, None, delay, history))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server, history, f"http://127.0.0.1:{server.server_port}"


def wait_for(condition, seconds=3.0):
    end = time.time() + seconds
    while time.time() < end:
        if condition():
            return True
        time.sleep(0.02)
    return False


class DisplayLinkTest(unittest.TestCase):
    def test_message_is_clean_and_short(self):
        m = display_link.build_message("CAMERA", "IN", "x" * 200, "OPEN\nABC|1234", True)
        self.assertEqual(len(m["hint"]), 60)
        self.assertNotIn("\n", m["result"])
        self.assertEqual(set(m), {"mode", "direction", "hint", "result", "ok"})

    def test_the_screen_gets_the_update_with_the_key(self):
        server, history, url = start_fake()
        screen = display_link.WifiDisplay(url, KEY)
        screen.show("CAMERA", "IN", "Point the plate at the camera", "OPEN ABC 1234: Welcome", True)
        self.assertTrue(wait_for(lambda: len(history) == 1))
        self.assertEqual(history[0]["result"], "OPEN ABC 1234: Welcome")
        self.assertTrue(history[0]["ok"])
        screen.close(); server.shutdown()

    def test_a_wrong_key_is_refused_and_does_not_crash_the_desk(self):
        server, history, url = start_fake()
        messages = []
        screen = display_link.WifiDisplay(url, "wrong", log=messages.append)
        screen.show("RFID", "OUT", "hint")
        self.assertTrue(wait_for(lambda: len(messages) == 1))
        self.assertEqual(history, [])
        screen.close(); server.shutdown()

    def test_a_board_that_is_off_never_blocks_the_gate_and_warns_once(self):
        messages = []
        screen = display_link.WifiDisplay("http://127.0.0.1:9", KEY, timeout=0.3, log=messages.append)   # nothing listens on port 9
        started = time.time()
        for i in range(20):
            screen.show("CAMERA", "IN", "hint", f"result {i}")
        self.assertLess(time.time() - started, 0.5)          # show() returns at once
        self.assertTrue(wait_for(lambda: len(messages) >= 1))
        time.sleep(0.6)
        self.assertEqual(len(messages), 1)                   # one warning, not one per update
        screen.close()

    def test_a_slow_board_only_gets_the_newest_update(self):
        server, history, url = start_fake(delay=0.4)
        screen = display_link.WifiDisplay(url, KEY, timeout=3.0)
        for i in range(6):
            screen.show("CAMERA", "IN", "hint", f"result {i}")
        self.assertTrue(wait_for(lambda: history and history[-1]["result"] == "result 5", 4.0))
        self.assertLess(len(history), 6)                     # the old ones were skipped
        screen.close(); server.shutdown()

    def test_the_fake_board_rejects_bad_messages(self):
        server, history, url = start_fake()
        request = urllib.request.Request(url + "/show", data=b"not json", method="POST", headers={"X-Device-Key": KEY})
        with self.assertRaises(urllib.error.HTTPError) as caught:
            urllib.request.urlopen(request, timeout=2)
        self.assertEqual(caught.exception.code, 400)
        server.shutdown()


if __name__ == "__main__":
    unittest.main()
