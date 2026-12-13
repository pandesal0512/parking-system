"""Run:  python tools/test_plate_logic.py   (no camera, board or backend needed; the OCR is replaced by a stub)"""
import unittest

import json
import threading
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

from plate_gate import RequestError, handle_read, make_handler
from plate_logic import board_answer, build_gate_payload, clean, normalize_tag, pick_plate


def box(x):
    return [[x, 0], [x + 50, 0], [x + 50, 20], [x, 20]]


class PickPlate(unittest.TestCase):
    def test_single_read(self):
        self.assertEqual(pick_plate([(box(0), "abc 1234", 0.9)]), "ABC1234")

    def test_two_pieces_are_joined_left_to_right(self):
        self.assertEqual(pick_plate([(box(200), "1234", 0.8), (box(0), "ABC", 0.9)]), "ABC1234")

    def test_ignores_extra_words_and_low_confidence(self):
        results = [(box(0), "PHILIPPINES", 0.95), (box(60), "ABC 1234", 0.8), (box(300), "X7", 0.2)]
        self.assertEqual(pick_plate(results), "ABC1234")

    def test_needs_letters_and_digits(self):
        self.assertIsNone(pick_plate([(box(0), "PHILIPPINES", 0.9)]))
        self.assertIsNone(pick_plate([(box(0), "12345", 0.9)]))
        self.assertIsNone(pick_plate([]))

    def test_clean(self):
        self.assertEqual(clean(" ab-12 "), "AB12")


class TagTest(unittest.TestCase):
    def test_normalize(self):
        self.assertEqual(normalize_tag("04:a3:b2:c1"), "04A3B2C1")
        self.assertEqual(normalize_tag(" 04-a3 b2.c1 "), "04A3B2C1")
        self.assertEqual(normalize_tag(""), "")
        self.assertEqual(normalize_tag(None), "")

    def test_rejects_things_that_are_not_tags(self):
        self.assertIsNone(normalize_tag("hello"))
        self.assertIsNone(normalize_tag("AB"))
        self.assertIsNone(normalize_tag("0" * 21))

    def test_payload_leaves_out_what_was_not_read(self):
        self.assertEqual(build_gate_payload("d1", "IN", "ABC1234", "04A3"),
                         {"deviceId": "d1", "direction": "IN", "identifier": "ABC1234", "rfidTag": "04A3"})
        self.assertEqual(build_gate_payload("d1", "OUT", None, "04A3"),
                         {"deviceId": "d1", "direction": "OUT", "rfidTag": "04A3"})
        self.assertEqual(build_gate_payload("d1", "OUT", "ABC1234", ""),
                         {"deviceId": "d1", "direction": "OUT", "identifier": "ABC1234"})

    def test_board_answer(self):
        self.assertEqual(board_answer({"allowed": False, "reason": "TAG_MISMATCH", "message": "No"}, "ABC1234"),
                         {"allowed": False, "message": "No", "plate": "ABC1234", "reason": "TAG_MISMATCH"})
        self.assertEqual(board_answer({"allowed": True, "message": "Welcome"}, None),
                         {"allowed": True, "message": "Welcome", "plate": ""})


class HandleReadTest(unittest.TestCase):
    PLATE_RESULT = [([[0, 0], [90, 0], [90, 20], [0, 20]], "ABC 1234", 0.9)]

    def run_read(self, direction="IN", tag="04:A3:B2:C1", results=None, override=None):
        sent = []

        def send(payload):
            sent.append(payload)
            return {"allowed": True, "message": "Welcome"}

        answer = handle_read(b"jpeg", direction, "gate-entry", tag,
                             lambda image: self.PLATE_RESULT if results is None else results, send, override)
        return answer, sent

    def test_plate_and_tag_are_sent_together(self):
        answer, sent = self.run_read()
        self.assertEqual(sent, [{"deviceId": "gate-entry", "direction": "IN", "identifier": "ABC1234", "rfidTag": "04A3B2C1"}])
        self.assertEqual(answer, {"allowed": True, "message": "Welcome", "plate": "ABC1234"})

    def test_plate_the_ocr_could_not_read_is_left_out_and_the_backend_decides(self):
        _, sent = self.run_read(results=[])
        self.assertEqual(sent, [{"deviceId": "gate-entry", "direction": "IN", "rfidTag": "04A3B2C1"}])

    def test_nothing_read_is_refused_without_asking_the_backend(self):
        answer, sent = self.run_read(tag="", results=[])
        self.assertEqual(sent, [])
        self.assertFalse(answer["allowed"])
        self.assertEqual(answer["reason"], "NO_READ")

    def test_plate_override_skips_the_ocr(self):
        def no_ocr(image):
            raise AssertionError("the OCR must not run")
        sent = []
        handle_read(b"jpeg", "OUT", "gate-exit", "", no_ocr, lambda p: sent.append(p) or {"allowed": True}, "ABC1234")
        self.assertEqual(sent[0]["identifier"], "ABC1234")
        self.assertEqual(sent[0]["direction"], "OUT")

    def test_bad_requests(self):
        with self.assertRaises(RequestError):
            self.run_read(direction="SIDEWAYS")
        with self.assertRaises(RequestError):
            self.run_read(tag="not a tag")
        with self.assertRaises(RequestError):
            handle_read(b"jpeg", "IN", "bad id!", "", lambda i: [], lambda p: {}, None)


class ServerTest(unittest.TestCase):
    """The real HTTP server on a free port, with the OCR and the backend replaced by stubs."""

    def setUp(self):
        self.sent, self.beats = [], []
        handler = make_handler(lambda image: HandleReadTest.PLATE_RESULT,
                               lambda payload: self.sent.append(payload) or {"allowed": True, "message": "Welcome"},
                               self.beats.append, "secret")
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.base = "http://127.0.0.1:%d" % self.server.server_address[1]

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def post(self, path, body=b"jpeg", **headers):
        req = urllib.request.Request(self.base + path, data=body, method="POST", headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read().decode("utf-8"))

    def test_read_returns_the_answer_for_the_board(self):
        status, body = self.post("/read", **{"X-Direction": "IN", "X-Device-Id": "gate-entry",
                                             "X-Rfid": "04A3B2C1", "X-Reader-Token": "secret"})
        self.assertEqual(status, 200)
        self.assertEqual(body, {"allowed": True, "message": "Welcome", "plate": "ABC1234"})
        self.assertEqual(self.sent[0]["rfidTag"], "04A3B2C1")

    def test_wrong_token_is_refused(self):
        status, body = self.post("/read", **{"X-Direction": "IN", "X-Device-Id": "gate-entry", "X-Reader-Token": "nope"})
        self.assertEqual(status, 401)
        self.assertFalse(body["allowed"])
        self.assertEqual(self.sent, [])

    def test_bad_direction_and_missing_picture_are_400(self):
        status, _ = self.post("/read", **{"X-Direction": "UP", "X-Device-Id": "gate-entry", "X-Reader-Token": "secret"})
        self.assertEqual(status, 400)
        status, _ = self.post("/read", body=b"", **{"X-Direction": "IN", "X-Device-Id": "gate-entry", "X-Reader-Token": "secret"})
        self.assertEqual(status, 400)

    def test_heartbeat_is_passed_on(self):
        status, body = self.post("/heartbeat", body=b"", **{"X-Device-Id": "gate-exit", "X-Reader-Token": "secret"})
        self.assertEqual((status, body), (200, {"ok": True}))
        self.assertEqual(self.beats, ["gate-exit"])


if __name__ == "__main__":
    unittest.main()

class FakeSerial:
    def __init__(self, replies):
        self.replies, self.written = list(replies), []

    def write(self, data):
        self.written.append(data.decode())

    def readline(self):
        return (self.replies.pop(0) if self.replies else "").encode()


class DisplayLinkFormat(unittest.TestCase):
    def test_line_has_five_fields_and_no_stray_separators(self):
        from plate_logic import DisplayLink
        line = DisplayLink.format_line("RFID", "IN", "Tap | the card", "OPEN 0000077727", True)
        self.assertEqual(line, "RFID|IN|Tap / the card|OPEN 0000077727|1\n")
        self.assertEqual(line.count("|"), 4)

    def test_photo_layout_only_sent_with_a_photo(self):
        body = build_gate_payload("d1", None, "", "04A3", "QUJD", "BOTH")
        self.assertEqual(body["photoLayout"], "BOTH")
        self.assertNotIn("photoLayout", build_gate_payload("d1", None, "", "04A3", None, "BOTH"))

    def test_refused_answer_sends_zero(self):
        from plate_logic import DisplayLink
        self.assertTrue(DisplayLink.format_line("CAMERA", "OUT", "x", "KEEP CLOSED", False).endswith("|0\n"))
