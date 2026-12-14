# Documentation

## For the people who run the system (`users/`)
Plain language, no programming needed.
| File | What it is for |
|---|---|
| [users/ADMIN_GUIDE.md](users/ADMIN_GUIDE.md) | **Start here.** What each computer needs, first-time installation overview, daily routine, forgotten password, gate offline, restoring a backup, looking after the server computer. |
| [users/BACKUP.md](users/BACKUP.md) | Backup and restore in Admin settings: how it works and how it stays safe. |
| [users/FIELD_TEST_RUNBOOK.md](users/FIELD_TEST_RUNBOOK.md) | The deployment-week test: start, daily checks, end of the week, issues log. |

## For developers, installers and the hardware team (`dev/`)
| File | What it is for |
|---|---|
| [dev/PROJECT_CONTEXT.md](dev/PROJECT_CONTEXT.md) | **Start here if you take the project over.** Decisions, reasons, change history, open items. |
| [dev/DEPLOYMENT.md](dev/DEPLOYMENT.md) | Setting up the server computer, the gate computer and user devices, step by step. |
| [dev/DATABASE_SETUP.md](dev/DATABASE_SETUP.md) | Installing MySQL and creating the database and user. |
| [dev/PYTHON_SETUP.md](dev/PYTHON_SETUP.md) | Python 3.12, EasyOCR and the plate reader environment. |
| [dev/CURRENT_SETUP.md](dev/CURRENT_SETUP.md) | **What is running right now:** the ESP32 camera through the gateway into the gate desk, the settings, start-up order and checks. |
| [dev/HARDWARE.md](dev/HARDWARE.md) | The gate desk, the device API (`/api/device/gate`, heartbeat), wiring notes. |
| [dev/SCREEN_BOARD.md](dev/SCREEN_BOARD.md) | The TFT screen board over Wi-Fi, and how to test it without the hardware. |
| [dev/ESP32_SETUP.md](dev/ESP32_SETUP.md), [dev/GATE_SETUP.md](dev/GATE_SETUP.md) | Optional: the older ESP32 camera board setup. |
| [dev/security-and-privacy.md](dev/security-and-privacy.md) | Personal data held, protections, known gaps, procedures, privacy checklist. |
