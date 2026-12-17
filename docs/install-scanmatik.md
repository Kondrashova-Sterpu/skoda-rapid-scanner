# Install Scanmatik J2534 (Windows)

Drivers are **not** bundled. Install from the vendor.

## Steps

1. Open [https://scanmatik.ru/](https://scanmatik.ru/) → SM2 downloads / J2534 PassThru package.
2. Install with admin rights. Typical DLL:
   - `C:\Program Files (x86)\Scanmatik\smj2534.dll`
3. Confirm registry (32-bit view):
   - `HKLM\SOFTWARE\WOW6432Node\PassThruSupport.04.04\`
   - Entry **Scanmatik - SM2 USB** with `FunctionLibrary` → `smj2534.dll`
4. Optional: **SM2 J2534-RP1210 Configurator** for Wi‑Fi/Bluetooth PassThru (still Windows).
5. Close the Scanmatik diagnostic app before using this scanner.
6. Install **JDK 17 Windows x86** for the bridge and **JDK 21 x64** for the Compose app — see [bridge-32bit.md](bridge-32bit.md).

## JVM bitness

| Process | JVM | Loads DLL? |
| --- | --- | --- |
| `scanner-desktop` | 64-bit OK | No — talks to bridge |
| `scanner-bridge` | **must be 32-bit** | Yes — JNA → `smj2534.dll` |

If the **desktop** process still errors with `%1 is not a Win32 application`, something is loading the DLL in-process (old build). Use a current build that goes through the bridge.

## Official API notes

[SM J2534/RP1210/DPDU Guide (PDF)](https://scanmatik.ru/downloads/SM_J2534_RP1210_DPDU_Guide_EN.pdf)

## Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| `%1 is not a Win32 application` | 64-bit process loading DLL — use bridge + x86 Java |
| Bridge JAR / java not found | Set `SKODA_BRIDGE_JAR` / `SKODA_BRIDGE_JAVA` |
| Device in use | Scanmatik app still open |
| Timeout | Ignition off / no ISO15765 |
| Empty device list | Driver not installed |
