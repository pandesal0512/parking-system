"""
Backup and restore for the parking system: the MySQL database plus the uploaded photos, in one dated zip.

  python tools/backup.py backup                       -> backups/parking-backup-YYYYMMDD-HHMMSS.zip
  python tools/backup.py list                         -> the backups found in backups/
  python tools/backup.py restore backups/<file>.zip   -> puts the database and photos back (asks first)

Needs the `mysqldump` and `mysql` programs (they come with MySQL) on the PATH. Standard library only.
Settings come from options or environment variables:
  --db-name  DB_NAME (parking_db)   --db-user DB_USER (parking_app)   --db-password DB_PASSWORD
  --db-host  DB_HOST (localhost)    --db-port DB_PORT (3306)
  --uploads  UPLOADS_DIR (uploads)  --out BACKUP_DIR (backups)
The password is handed to MySQL through the MYSQL_PWD variable, never on the command line.

Restore: stop the backend first. The current uploads folder is kept as uploads.before-restore-<time>, nothing is deleted.
"""
import argparse
import datetime
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

PREFIX = "parking-backup-"


def settings(args):
    return {
        "name": args.db_name or os.environ.get("DB_NAME", "parking_db"),
        "user": args.db_user or os.environ.get("DB_USER", "parking_app"),
        "password": args.db_password if args.db_password is not None else os.environ.get("DB_PASSWORD", ""),
        "host": args.db_host or os.environ.get("DB_HOST", "localhost"),
        "port": str(args.db_port or os.environ.get("DB_PORT", "3306")),
        "uploads": args.uploads or os.environ.get("UPLOADS_DIR", "uploads"),
        "out": args.out or os.environ.get("BACKUP_DIR", "backups"),
    }


def mysql_env(cfg):
    env = dict(os.environ)
    if cfg["password"]:
        env["MYSQL_PWD"] = cfg["password"]
    return env


def connection(cfg):
    return ["-h", cfg["host"], "-P", cfg["port"], "-u", cfg["user"]]


def need(program):
    if shutil.which(program) is None:
        sys.exit(f"Cannot find '{program}'. Install MySQL's command line tools or add them to the PATH.")


def dump_database(cfg, target):
    need("mysqldump")
    cmd = ["mysqldump", *connection(cfg), "--single-transaction", "--routines", "--default-character-set=utf8mb4",
           "--result-file=" + target, cfg["name"]]
    result = subprocess.run(cmd, env=mysql_env(cfg), capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit("mysqldump failed: " + (result.stderr.strip() or "unknown error"))


def do_backup(args):
    cfg = settings(args)
    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    os.makedirs(cfg["out"], exist_ok=True)
    target = os.path.join(cfg["out"], f"{PREFIX}{stamp}.zip")
    files = 0
    with tempfile.TemporaryDirectory() as tmp:
        sql = os.path.join(tmp, "database.sql")
        if not args.no_db:
            dump_database(cfg, sql)
        # Written under a temporary name first so a failed run never leaves a half-made backup behind.
        partial = target + ".part"
        with zipfile.ZipFile(partial, "w", zipfile.ZIP_DEFLATED) as z:
            if not args.no_db:
                z.write(sql, "database.sql")
            if os.path.isdir(cfg["uploads"]):
                for folder, _, names in os.walk(cfg["uploads"]):
                    for n in names:
                        full = os.path.join(folder, n)
                        z.write(full, "uploads/" + os.path.relpath(full, cfg["uploads"]).replace(os.sep, "/"))
                        files += 1
            z.writestr("manifest.json", json.dumps({
                "created": datetime.datetime.now().isoformat(timespec="seconds"),
                "database": None if args.no_db else cfg["name"],
                "files": files}, indent=2))
        os.replace(partial, target)
    print(f"Backup saved: {target}  ({files} photo/file(s){', no database' if args.no_db else ''})")
    return target


def do_list(args):
    cfg = settings(args)
    names = sorted(n for n in os.listdir(cfg["out"]) if n.startswith(PREFIX) and n.endswith(".zip")) \
        if os.path.isdir(cfg["out"]) else []
    if not names:
        print("No backups in " + cfg["out"])
    for n in names:
        print(f"{n}  {os.path.getsize(os.path.join(cfg['out'], n)) / 1024:.0f} KB")


def do_restore(args):
    cfg = settings(args)
    if not os.path.isfile(args.file):
        sys.exit("Backup file not found: " + args.file)
    with zipfile.ZipFile(args.file) as z:
        if z.testzip() is not None:
            sys.exit("This backup file is damaged. Nothing was changed.")
        names = z.namelist()
        has_db = "database.sql" in names
        if any(n.startswith("/") or ".." in n.split("/") for n in names):
            sys.exit("This backup file has unsafe paths. Nothing was changed.")
        print(f"Restoring {args.file}\n  database: {'yes -> ' + cfg['name'] if has_db and not args.no_db else 'no'}\n  uploads : {cfg['uploads']}")
        print("This REPLACES the current database content. Stop the backend first.")
        if not args.yes and input("Type RESTORE to continue: ").strip() != "RESTORE":
            sys.exit("Cancelled. Nothing was changed.")
        if has_db and not args.no_db:
            need("mysql")
            with tempfile.TemporaryDirectory() as tmp:
                z.extract("database.sql", tmp)
                with open(os.path.join(tmp, "database.sql"), "rb") as f:
                    result = subprocess.run(["mysql", *connection(cfg), cfg["name"]], stdin=f,
                                            env=mysql_env(cfg), capture_output=True, text=True)
            if result.returncode != 0:
                sys.exit("mysql failed: " + (result.stderr.strip() or "unknown error"))
        members = [n for n in names if n.startswith("uploads/") and not n.endswith("/")]
        if members:
            if os.path.isdir(cfg["uploads"]):
                saved = cfg["uploads"].rstrip("/\\") + ".before-restore-" + datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
                os.replace(cfg["uploads"], saved)
                print("The old uploads folder was kept as " + saved)
            for n in members:
                dest = os.path.join(cfg["uploads"], *n.split("/")[1:])
                os.makedirs(os.path.dirname(dest), exist_ok=True)
                with z.open(n) as src, open(dest, "wb") as out:
                    shutil.copyfileobj(src, out)
    print("Restore finished. Start the backend again.")


def main(argv=None):
    p = argparse.ArgumentParser(description="Backup and restore the parking database and photos.")
    for flag in ("--db-name", "--db-user", "--db-password", "--db-host", "--db-port", "--uploads", "--out"):
        p.add_argument(flag)
    p.add_argument("--no-db", action="store_true", help="photos only (skip the database)")
    sub = p.add_subparsers(dest="command", required=True)
    sub.add_parser("backup")
    sub.add_parser("list")
    r = sub.add_parser("restore")
    r.add_argument("file")
    r.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    args = p.parse_args(argv)
    {"backup": do_backup, "list": do_list, "restore": do_restore}[args.command](args)


if __name__ == "__main__":
    main()
