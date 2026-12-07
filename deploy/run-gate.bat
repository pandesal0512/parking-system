@echo off
REM ==============================================================
REM  Plate reader for the GATE COMPUTER. Run it after run-server.bat is running
REM  on the server computer. The full guide is docs\DEPLOYMENT.md.
REM
REM  Set the values below on THIS computer. Only the values in the
REM  "change these" block need editing. Keep this file private (it holds a key).
REM ==============================================================

REM --- change these -----------------------------------------------
REM Address of the SERVER computer. Never localhost (that means this computer).
set "SERVER=http://192.168.0.151:8080"
REM Must be the same as DEVICE_API_KEY on the server computer.
set "DEVICE_API_KEY=GateKey2026Mabini"
REM How this computer runs Python 3.12: "py -3.12", or the full path to python.exe.
set "PYTHON=py -3.12"
REM The camera: 0 = the laptop camera, or a phone's stream address like http://PHONE_ADDRESS:8080/video
set "CAMERA=0"
REM Starting mode: CAMERA or RFID. Switch any time in the window with the M key.
set "MODE=CAMERA"
REM ----------------------------------------------------------------

set "PARKING_BACKEND=%SERVER%"

cd /d "%~dp0"
%PYTHON% "%~dp0..\tools\gate_desk.py" --backend "%SERVER%" --camera %CAMERA% --mode %MODE% --direction IN
pause
