@echo off
REM ==============================================================
REM  Starts the parking system on the SERVER COMPUTER. The full guide is
REM  docs\DEPLOYMENT.md. Keep this file private (it holds passwords and keys).
REM
REM  Needs: Java 21 and MySQL 8 with the parking_db database on this computer.
REM  The jar (parking-system-0.1.0.jar) must be in this same folder.
REM ==============================================================

REM --- change these -----------------------------------------------
REM Database password for the MySQL user parking_app. Must match MySQL.
set "SPRING_DATASOURCE_PASSWORD=admin123456789"
REM Long random text, at least 32 characters. Keeps logins valid across restarts.
set "JWT_SECRET=ParkingSys2026KeyXq7mRt9LwVb4ZnHc8"
REM Password for the first super admin account (used only when it is created).
REM At least 10 characters, with letters and numbers, and not a common password.
set "SEED_ADMIN_PASSWORD=admin123456789"
REM Must be the same as DEVICE_API_KEY on the gate computer (run-gate.bat).
set "DEVICE_API_KEY=GateKey2026Mabini"
REM Database location. Keep localhost when MySQL is on this computer.
set "SPRING_DATASOURCE_URL=jdbc:mysql://localhost:3306/parking_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Manila"
REM ----------------------------------------------------------------

set "SPRING_PROFILES_ACTIVE=local"
set "SPRING_DATASOURCE_USERNAME=parking_app"

if "%JWT_SECRET%"=="CHANGE_ME_TO_A_LONG_RANDOM_STRING_OF_32_OR_MORE_CHARACTERS" (
  echo Please edit run-server.bat and set your own values first.
  pause
  exit /b 1
)

cd /d "%~dp0"
java -jar parking-system-0.1.0.jar
pause