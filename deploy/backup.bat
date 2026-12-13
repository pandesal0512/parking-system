@echo off
REM Double-click to back up the database and photos into the backups folder.
REM Edit DB_USER / DB_PASSWORD / DB_NAME below (same as application-local.properties). Needs MySQL's bin folder on the PATH.
cd /d "%~dp0.."
set DB_NAME=parking_db
set DB_USER=parking_app
set DB_PASSWORD=CHANGE_ME
python tools\backup.py backup
pause
