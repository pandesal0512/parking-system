@echo off
REM Starts the server, waits for it to start, then starts the gate desk (two USB cameras + RFID).
REM For testing on ONE computer only. In real use the server and the gate are separate computers:
REM run-server.bat on the server computer, run-gate-desk.bat on the gate computer.
cd /d "%~dp0"

start "Parking Server" cmd /k call "%~dp0run-server.bat"

echo Waiting for the server to start...
timeout /t 30 /nobreak >nul

start "Gate Desk" cmd /k call "%~dp0run-gate-desk.bat"
exit
