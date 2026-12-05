# Python setup for the plate reader (Windows)

Do this on the **gate computer**, the one that runs the plate reader. It needs no camera: the ESP32-S3 camera boards
send it their pictures over Wi-Fi. Choose any folder for the Python environment and write its path as `<python-folder>`
below. Write the project's location as `<project-folder>`. The IntelliJ steps are only for a developer's own computer.

This guide sets up Python, the OCR library and IntelliJ so that `tools/plate_gate.py` and `camera_test.py` run. It
covers the problems the team hit, so follow it in order.

The plate reader needs **Python 3.12**. Do not use the newest Python (3.13 or 3.15) for this project. Some of the libraries it depends on have no ready-made package for the newest versions, so pip tries to build them from source, which needs a C++ compiler and fails on a normal laptop.

## 1. Install Python 3.12

Open PowerShell and run:

```
winget install Python.Python.3.12
```

If `winget` is not recognised, download **Python 3.12** from python.org instead and tick **Add python.exe to PATH** on the first screen of the installer.

Close and reopen PowerShell, then check the version:

```
py -3.12 --version
```

It should print `Python 3.12.x`. If it says the version is not found, install Python 3.12 again.

## 2. Create a separate environment for the plate reader

A virtual environment keeps the OCR libraries separate from everything else on the laptop, and it stays outside the
project folder so nothing is added to the code.

```
py -3.12 -m venv <python-folder>
```

Check that it is the right Python:

```
<python-folder>\Scripts\python.exe --version
```

It should print `Python 3.12.x`.

## 3. Install the libraries

Run this on **one line**:

```
<python-folder>\Scripts\python.exe -m pip install easyocr
```

This takes several minutes, because PyTorch is large (about 130 MB). Wait for the prompt to come back. EasyOCR brings
the image library (OpenCV) with it. The end of the output should say `Successfully installed ... easyocr ...`. The red
text earlier in the output is normal.

Do **not** run the `activate` script, and do not paste pip's output back into PowerShell. Pasting the output makes PowerShell try to run each line as a command, which causes a stream of errors.

## 4. Check that everything loads

Run this on one line:

```
<python-folder>\Scripts\python.exe -c "import cv2, easyocr; print('ready')"
```

The first run can take 30 to 90 seconds, because it loads PyTorch. When it prints `ready`, the libraries are installed correctly.

If the prompt looks stuck with no output, wait. If it's still blank after three minutes, press **Ctrl+C** once and run the command again.

## 5. Point IntelliJ at the environment

IntelliJ must use the same Python as the one you just set up, or the script will fail with `No module named easyocr`.

1. Open the project in IntelliJ.
2. Go to **File > Settings > Project: parking-system > Python Interpreter**. If you can't see **Project: parking-system**, clear the search box first and scroll the left panel.
3. Click the gear icon and choose **Add Interpreter > Add Local Interpreter**.
4. Select **Select existing**.
5. Set **Type** to **Python**, and in **Python path** enter:
   `<python-folder>\Scripts\python.exe`
6. Click **OK**.

Do not choose **Generate new** or **Virtualenv**. That creates a new empty environment inside the project, and the OCR
libraries won't be in it.

## 6. Create a run configuration

1. Open the `tools\plate_gate.py` file, or any Python file in `tools`.
2. Click the run configuration dropdown at the top right, then **Edit Configurations**.
3. Click **+** and choose **Python**.
4. Set:
    - **Name:** `plate_gate`
    - **Interpreter:** the `<python-folder>\Scripts\python.exe` entry
    - **Script path:** the full path to `tools\plate_gate.py`
    - **Environment variables:** `DEVICE_API_KEY=your-device-key` (and `READER_TOKEN=your-token` if the boards use one)
    - **Working directory:** the project folder, `<project-folder>`
5. Click **OK**, then press the green **Run** arrow.

Make a second configuration the same way for `camera_test.py` (parameter: `http://<board address>`) if you want to check
a board's camera.

## 7. First run: downloads

The first time EasyOCR runs, it downloads its reading models (about 100 MB in total). The console shows `Downloading detection model` and `Downloading recognition model`. Wait for both to reach 100%.

Later runs start much faster, because the models are kept on the laptop.

The `UserWarning` about `torch.quantize_per_tensor` is harmless. It is a deprecation notice from PyTorch, not an error.

## Problems we hit, and fixes

| What you see                                                                   | Cause                                                                                           | Fix                                                                                                                                                         |
|--------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `pip : The term 'pip' is not recognized`                                       | Python is not on PATH                                                                           | Use `py -3.12 -m pip ...`, or reinstall Python 3.12 with **Add to PATH** ticked                                                                             |
| `'py' is not recognized`                                                       | The Python launcher is not installed                                                            | Install Python 3.12 from python.org or with winget                                                                                                          |
| `Preparing metadata ... error` for scikit-image, mentioning `Unknown compiler` | Python 3.15 is too new, so pip tries to build from source                                       | Use Python 3.12 (step 1)                                                                                                                                    |
| `Invalid requirement: 'easyocrC:\...activate'`                                 | The `activate` command was pasted onto the same line as pip                                     | Run one command per line, and skip `activate`                                                                                                               |
| `unknown option --version` or `usage: ... python.exe`                          | Commands were pasted together in the terminal                                                   | Press Ctrl+C, then paste one command at a time                                                                                                              |
| `Error: Please specify a Python SDK` in the run window                         | IntelliJ has no interpreter set                                                                 | Set the interpreter (step 5)                                                                                                                                |
| `No module named cv2` or `No module named easyocr`                             | IntelliJ is using a different Python from the one with the libraries                            | Set the interpreter to `<python-folder>\Scripts\python.exe` (step 5)                                                                                        |
| `CERTIFICATE_VERIFY_FAILED` during the model download                          | Python can't verify the download server's certificate, often because antivirus intercepts HTTPS | Run `<python-folder>\Scripts\python.exe -m pip install --upgrade certifi`, then run again. If it still fails, turn off the antivirus HTTPS scanning briefly |
| `Could not get a picture` from `camera_test.py`                                | The board's address is wrong, or the board is not on the same Wi-Fi                             | Use the address the board prints in the Serial Monitor, and open `http://<board address>/capture` in a browser first                                        |
| The boards cannot reach the reader                                             | The Windows firewall blocked Python                                                             | Allow Python on Private networks, and test `http://<laptop address>:8090/health` from a phone                                                               |
| `(nothing read)`                                                               | OCR can't find text in the picture                                                              | Move the plate closer so it fills the picture, aim the camera (`/capture`), and improve the light                                                           |

## Quick checklist

- [ ] `py -3.12 --version` shows 3.12
- [ ] `<python-folder>\Scripts\python.exe --version` shows 3.12
- [ ] The `import cv2, easyocr` check prints `ready`
- [ ] IntelliJ's interpreter is `<python-folder>\Scripts\python.exe`
- [ ] The run configuration uses that interpreter and the project folder as its working directory
- [ ] `python tools\plate_gate.py --test-image car.jpg --rfid 04A3B2C1` prints an answer

## The boards

`tools/plate_gate.py` listens on port 8090 for the ESP32-S3 camera boards (`--port` changes it). It needs no camera. The
boards, the sketch and the wiring are in `docs/ESP32_SETUP.md`, and the API is in `docs/HARDWARE.md`.
