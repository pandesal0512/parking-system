import os
import tempfile
import unittest
from datetime import datetime

from scan_queue import DeskWatcher, ScanQueue, fetch_field_test, MAX_ATTEMPTS


def ok(payload):
    return {"allowed": True, "reason": "PILOT"}


class ScanQueueTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.q = ScanQueue(os.path.join(self.dir.name, "queue"))

    def tearDown(self):
        self.dir.cleanup()

    def test_add_keeps_time_and_id(self):
        sid = self.q.add({"deviceId": "gate-entry", "identifier": "ABC1234"}, datetime(2026, 12, 14, 3, 41, 7, 999))
        self.assertEqual(self.q.count(), 1)
        seen = []
        self.q.flush(lambda p: seen.append(p) or ok(p))
        self.assertEqual(seen[0]["scannedAt"], "2026-12-14T03:41:07")
        self.assertEqual(seen[0]["clientScanId"], sid)
        self.assertEqual(seen[0]["identifier"], "ABC1234")
        self.assertEqual(self.q.count(), 0)

    def test_sent_oldest_first(self):
        for plate in ("AAA1111", "BBB2222", "CCC3333"):
            self.q.add({"identifier": plate})
        order = []
        self.q.flush(lambda p: order.append(p["identifier"]) or ok(p))
        self.assertEqual(order, ["AAA1111", "BBB2222", "CCC3333"])

    def test_server_down_keeps_everything_and_stops(self):
        for plate in ("AAA1111", "BBB2222"):
            self.q.add({"identifier": plate})
        calls = []
        sent = self.q.flush(lambda p: calls.append(p) or {"reason": "BACKEND_DOWN"})
        self.assertEqual((sent, len(calls), self.q.count()), (0, 1, 2))     # stopped at the first failure

    def test_a_scan_is_deleted_only_after_the_server_answered(self):
        self.q.add({"identifier": "AAA1111"})
        self.q.add({"identifier": "BBB2222"})
        answers = iter([ok(None), {"reason": "BACKEND_DOWN"}])
        sent = self.q.flush(lambda p: next(answers))
        self.assertEqual((sent, self.q.count()), (1, 1))

    def test_field_test_off_answer_deletes_the_file(self):
        self.q.add({"identifier": "AAA1111"})
        self.q.flush(lambda p: {"allowed": False, "reason": "FIELD_TEST_OFF"})
        self.assertEqual(self.q.count(), 0)

    def test_a_file_the_server_keeps_refusing_is_set_aside(self):
        self.q.add({"identifier": "AAA1111"})
        self.q.add({"identifier": "BBB2222"})
        for _ in range(MAX_ATTEMPTS):
            self.q.flush(lambda p: {"reason": "SERVER_ERROR"} if p["identifier"] == "AAA1111" else ok(p))
        self.assertEqual(len(os.listdir(self.q.failed)), 1)
        self.q.flush(ok)
        self.assertEqual(self.q.count(), 0)         # the one behind it is no longer blocked

    def test_broken_file_is_set_aside(self):
        self.q.add({"identifier": "AAA1111"})
        name = self.q.pending()[0]
        with open(os.path.join(self.q.folder, name), "w") as f:
            f.write("{not json")
        self.q.flush(ok)
        self.assertEqual((self.q.count(), len(os.listdir(self.q.failed))), (0, 1))

    def test_queue_survives_a_restart(self):
        self.q.add({"identifier": "AAA1111"})
        again = ScanQueue(self.q.folder)
        self.assertEqual(again.count(), 1)


class DeskWatcherTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.q = ScanQueue(os.path.join(self.dir.name, "queue"))

    def tearDown(self):
        self.dir.cleanup()

    def test_unreachable_server_keeps_scans_and_reports_it(self):
        self.q.add({"identifier": "AAA1111"})
        w = DeskWatcher(lambda: None, self.q, ok)
        w.step()
        self.assertEqual((w.reachable, w.field_test, self.q.count()), (False, None, 1))

    def test_server_back_uploads_the_queue(self):
        self.q.add({"identifier": "AAA1111"})
        self.q.add({"identifier": "BBB2222"})
        w = DeskWatcher(lambda: True, self.q, ok)
        w.step()
        self.assertEqual((w.reachable, w.field_test, self.q.count(), w.uploaded), (True, True, 0, 2))

    def test_last_known_field_test_state_is_kept_while_unreachable(self):
        states = iter([True, None])
        w = DeskWatcher(lambda: next(states), self.q, ok)
        w.step()
        w.step()
        self.assertEqual((w.reachable, w.field_test), (False, True))

    def test_real_function_returns_none_when_nothing_listens(self):
        self.assertIsNone(fetch_field_test("http://127.0.0.1:9", "key", timeout=1))


if __name__ == "__main__":
    unittest.main()
