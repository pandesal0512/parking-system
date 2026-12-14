@echo off
REM ==============================================================
REM  Gate desk for the GATE COMPUTER: two USB cameras (IN and OUT) and the USB RFID reader.
REM  Run it after run-server.bat is running on the server computer. The full guide is docs\DEPLOYMENT.md.
REM
REM  Set the values below on THIS computer. Keep this file private (it holds a key).
REM  Not sure which camera number is which? Run:  py -3.12 tools\gate_desk.py --list-cameras
REM ==============================================================

REM --- change these -----------------------------------------------
REM Address of the SERVER computer. Never localhost (that means this computer).
set "SERVER=http://192.168.0.151:8080"
REM Must be the same as DEVICE_API_KEY on the server computer.
set "DEVICE_API_KEY=GateKey2026Mabini"
REM How this computer runs Python 3.12: "py -3.12", or the full path to python.exe.
set "PYTHON=C:\Users\Asus\pyenv\camera\Scripts\python.exe"
REM Camera numbers (0 is usually the laptop's own camera). Plug the two cameras into separate USB ports.
set "CAMERA_IN=still:http://192.168.1.14/api/v1/camera/live"
set "CAMERA_OUT=none"
REM Starting mode of both lanes: CAMERA or RFID. Switch a lane any time with 1/2 and M in the window.
set "MODE=CAMERA"
REM Address of the TFT screen board on your router (it needs a fixed address there). Leave empty when there is no screen yet.
REM Example: http://192.168.0.160
set "DISPLAY_URL="
REM ----------------------------------------------------------------

set "PARKING_BACKEND=%SERVER%"

cd /d "%~dp0"
%PYTHON% "%~dp0..\tools\gate_desk.py" --backend "%SERVER%" --camera-in %CAMERA_IN% --camera-out %CAMERA_OUT% --mode %MODE% --display-url "%DISPLAY_URL%"
pause
