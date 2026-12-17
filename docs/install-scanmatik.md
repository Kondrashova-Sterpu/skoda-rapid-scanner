# Install Scanmatik J2534 (Windows)

Drivers are **not** bundled in this repo. Install from the vendor.

## Steps

1. Open [https://scanmatik.ru/](https://scanmatik.ru/) → Downloads / support for **SM2** (Scanmatik-2).
2. Download the official driver / software package that includes **J2534 PassThru**.
3. Install with admin rights. Typical DLL after install:
   - `C:\Program Files (x86)\Scanmatik\smj2534.dll` (SM2 USB)
4. Confirm registration (32-bit view):
   - `HKLM\SOFTWARE\WOW6432Node\PassThruSupport.04.04\`
   - Entry similar to **Scanmatik - SM2 USB** with `FunctionLibrary` pointing at `smj2534.dll`
5. Optional: run **SM2 J2534-RP1210 Configurator** to add Wi‑Fi/Bluetooth PassThru connections (still Windows J2534).
6. **Close** the Scanmatik diagnostic application before using this scanner (vendor guideline: J2534 and the OEM-style app should not share the VCI at once).
7. Plug SM2 into USB, OBD cable into the Rapid, ignition ON.
8. Use **32-bit Python**, then **J2534 connect** in the app (or verify with **List devices**).

## Official API notes

Vendor guide (EN): [SM J2534/RP1210/DPDU Guide PDF](https://scanmatik.ru/downloads/SM_J2534_RP1210_DPDU_Guide_EN.pdf)

## Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| `cannot load … smj2534.dll` | 64-bit Python — switch to 32-bit |
| Device in use | Scanmatik app still open |
| Timeout on requests | Ignition off, wrong protocol, car not OBD-ready |
| Empty device list | Driver not installed / registry missing |

## Python check

```powershell
py -0p
# pick an x86 interpreter, then:
python -c "import struct; print(struct.calcsize('P')*8)"  # expect 32
```
