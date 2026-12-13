import os
import stat
import tempfile
import unittest
import zipfile

import backup


def fake_program(folder, name, body):
    path = os.path.join(folder, name)
    with open(path, "w") as f:
        f.write("#!/bin/sh\n" + body + "\n")
    os.chmod(path, os.stat(path).st_mode | stat.S_IEXEC)


class BackupTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.bin = os.path.join(self.tmp, "bin")
        os.makedirs(self.bin)
        # a pretend MySQL: mysqldump writes a file, mysql copies its input to restored.sql
        fake_program(self.bin, "mysqldump", 'for a; do case "$a" in --result-file=*) echo "-- dump pw=$MYSQL_PWD" > "${a#--result-file=}";; esac; done')
        fake_program(self.bin, "mysql", f'cat > "{self.tmp}/restored.sql"')
        self.old_path = os.environ["PATH"]
        os.environ["PATH"] = self.bin + os.pathsep + self.old_path
        self.uploads = os.path.join(self.tmp, "uploads")
        os.makedirs(os.path.join(self.uploads, "gate-photos"))
        with open(os.path.join(self.uploads, "gate-photos", "a.jpg"), "wb") as f:
            f.write(b"photo-a")
        self.out = os.path.join(self.tmp, "backups")
        self.common = ["--uploads", self.uploads, "--out", self.out, "--db-password", "secret"]

    def tearDown(self):
        os.environ["PATH"] = self.old_path

    def make(self):
        return backup.do_backup(backup.argparse.Namespace(
            db_name=None, db_user=None, db_password="secret", db_host=None, db_port=None,
            uploads=self.uploads, out=self.out, no_db=False))

    def test_backup_holds_database_photos_and_manifest(self):
        path = self.make()
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            self.assertIn("database.sql", names)
            self.assertIn("uploads/gate-photos/a.jpg", names)
            self.assertIn("manifest.json", names)
            self.assertIn("pw=secret", z.read("database.sql").decode())   # the password reached MySQL by environment
        self.assertFalse(any(n.endswith(".part") for n in os.listdir(self.out)))

    def test_restore_puts_photos_back_and_keeps_the_old_folder(self):
        path = self.make()
        os.remove(os.path.join(self.uploads, "gate-photos", "a.jpg"))
        with open(os.path.join(self.uploads, "other.txt"), "w") as f:
            f.write("new")
        backup.main([*self.common, "restore", path, "--yes"])
        with open(os.path.join(self.uploads, "gate-photos", "a.jpg"), "rb") as f:
            self.assertEqual(f.read(), b"photo-a")
        kept = [n for n in os.listdir(self.tmp) if n.startswith("uploads.before-restore-")]
        self.assertEqual(len(kept), 1)
        self.assertTrue(os.path.isfile(os.path.join(self.tmp, "restored.sql")))

    def test_restore_refuses_without_confirmation(self):
        path = self.make()
        import builtins
        original = builtins.input
        builtins.input = lambda _="": "no"
        try:
            with self.assertRaises(SystemExit):
                backup.main([*self.common, "restore", path])
        finally:
            builtins.input = original
        self.assertFalse(os.path.exists(os.path.join(self.tmp, "restored.sql")))

    def test_failed_dump_leaves_no_backup(self):
        fake_program(self.bin, "mysqldump", "echo boom >&2; exit 2")
        with self.assertRaises(SystemExit):
            self.make()
        self.assertEqual([n for n in os.listdir(self.out) if n.startswith("parking-backup")] if os.path.isdir(self.out) else [], [])

    def test_unsafe_paths_in_a_backup_are_refused(self):
        bad = os.path.join(self.tmp, "bad.zip")
        with zipfile.ZipFile(bad, "w") as z:
            z.writestr("uploads/../evil.txt", "x")
        with self.assertRaises(SystemExit):
            backup.main([*self.common, "restore", bad, "--yes"])


if __name__ == "__main__":
    unittest.main()
