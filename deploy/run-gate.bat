@echo off
REM ==============================================================
REM  Gate computer launcher: camera for plates, USB RFID reader for cards,
REM  and the ESP32 screen (optional). Run after run-server.bat is running.
REM  The full guide is docs\DEPLOYMENT.md. Keep this file private (it holds a key).
REM ==============================================================

REM --- change these -----------------------------------------------
REM Address of the SERVER computer. Use localhost when the server is on this computer.
set "SERVER=http://localhost:8080"
REM Must be the same as DEVICE_API_KEY on the server computer.
set "DEVICE_API_KEY=GateKey2026Mabini"
REM How this computer runs Python 3.12: "py -3.12", or the full path to python.exe.
set "PYTHON=C:\Users\Asus\pyenv\camera\Scripts\python.exe"
REM The camera: 0 = the laptop camera.
set "CAMERA=0"
REM Starting mode: RFID (tap a card) or CAMERA (read the plate). Switch any time with the M key.
set "MODE=RFID"
REM The ESP32 screen's COM port (Device Manager > Ports). Leave empty if the screen is not used.
set "DISPLAY_PORT=COM15"
REM Direction for plates: IN or OUT. Cards decide their own direction.
set "DIRECTION=IN"
REM ----------------------------------------------------------------

set "PARKING_BACKEND=%SERVER%"
set "SCREEN="
if not "%DISPLAY_PORT%"=="" set "SCREEN=--display %DISPLAY_PORT%"

cd /d "%~dp0"
%PYTHON% "%~dp0..\tools\gate_test_one_camera.py" --backend "%SERVER%" --camera %CAMERA% --mode %MODE% --direction %DIRECTION% %SCREEN%
pause
