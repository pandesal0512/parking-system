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
REM Cameras. One camera only (the gate computer's own camera): --in-cam 0 --out-cam -1
REM A phone as the exit camera: --in-cam 0 --out-cam http://PHONE_ADDRESS:8080/video
set "CAMERAS=--in-cam 0 --out-cam -1"
REM The ESP32 board's COM port (Device Manager > Ports). Leave empty if there is no board.
set "ESP32_PORT="
REM ----------------------------------------------------------------

set "PARKING_BACKEND=%SERVER%"
set "BOARD="
if not "%ESP32_PORT%"=="" set "BOARD=--esp32 %ESP32_PORT%"

cd /d "%~dp0"
%PYTHON% "%~dp0..\tools\plate_gate.py" %CAMERAS% %BOARD%
pause
