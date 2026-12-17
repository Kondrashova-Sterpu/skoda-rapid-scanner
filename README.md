# Skoda Rapid Scanner (Scanmatik-2 / J2534)

Origin: [stereksterina/skoda-rapid-scanner](https://origin.cursor.com/git/stereksterina/skoda-rapid-scanner.git)

Windows MVP diagnostic mini-app for **Škoda Rapid 2018** via **Scanmatik SM2** PassThru.

**Stack:** Python 3.10+ (stdlib + Tkinter). Chosen over C# for faster home-lab iteration, easy mock testing on Linux CI, and a clear path to a thin 32-bit native bridge later if needed.

## What works (MVP)

| Feature | Status |
| --- | --- |
| Connect (Mock) | Done — no hardware |
| Connect (J2534 Scanmatik) | Scaffolded — needs Windows + driver + **32-bit Python** |
| List J2534 devices | Done (Windows registry) |
| List ECUs (address sweep) | Best-effort probe of known OBD/VAG IDs |
| Read / clear OBD DTCs | Done (Mode 03 / 04) |
| Read / clear UDS DTCs | Done (0x19 / 0x14) |
| Live engine params | Done (RPM, speed, coolant, MAP, throttle, IAT) |
| Coding / flashing | **Out of scope** (intentionally not implemented) |

## Requirements

- Windows 10/11 for real hardware
- Scanmatik SM2 + J2534 driver from [scanmatik.ru](https://scanmatik.ru/) (see [docs/install-scanmatik.md](docs/install-scanmatik.md))
- **32-bit CPython** to `LoadLibrary` `smj2534.dll` (the vendor DLL is 32-bit)
- Or any Python 3.10+ for **Mock** mode (Linux/macOS/Windows)

## Quick start

```powershell
cd <this-repo>
py -3.12-32 -m venv .venv   # prefer 32-bit on Windows for J2534
.\.venv\Scripts\activate
pip install -e ".[dev]"
python -m skoda_scanner          # GUI
pytest                           # mock tests
```

Linux / without adapter:

```bash
python3 -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
python -c "from skoda_scanner.session import DiagnosticSession; s=DiagnosticSession(); s.connect_mock(); print(s.read_vin(), s.read_live())"
pytest
```

## Architecture

See [ARCHITECTURE.md](ARCHITECTURE.md) and the Android sketch in [docs/android-path.md](docs/android-path.md).

## Safety

- Ignition ON, engine as required by the procedure; do not clear DTCs before recording them.
- Never use this tool for coding, flashing, or immobilizer work.
- Close the official Scanmatik diagnostic app while using J2534 (driver guideline).
