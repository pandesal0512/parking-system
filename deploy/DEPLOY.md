# Deploy folder

The launchers in this folder start the system:

- `run-server.bat`: on the **server computer**.
- `run-gate-desk.bat`: on the **gate computer**. The real gate program: two USB cameras (IN and OUT lanes), the USB RFID reader as a backup, and the optional Wi-Fi screen.
- `start-all.bat`: starts the server and the gate desk on one computer, for testing only.
- `run-gate.bat`: the one-camera **test** tool (`gate_test_one_camera.py`). Not for real use.

Before you use them, read **docs/dev/DEPLOYMENT.md**. It explains which computer each file goes on, which values to set, and how to check that everything works.
The people who run the system day to day should read **docs/users/ADMIN_GUIDE.md**.

Keep the `.bat` files private: they hold passwords and the device key. Never put them on GitHub. Do not keep an `uploads` folder inside `deploy`: it holds people's documents and photos.
