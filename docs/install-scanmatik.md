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
6. Use a **32-bit JDK**, then **J2534 connect** in the app.

## JVM bitness check

```text
java -version
# Ensure you launched a 32-bit JDK (vendor installers label x86 / win32).
# On 64-bit-only JDK, JNA LoadLibrary of smj2534.dll will fail — use Mock until a 32-bit JDK or bridge is available.
```

## Official API notes

[SM J2534/RP1210/DPDU Guide (PDF)](https://scanmatik.ru/downloads/SM_J2534_RP1210_DPDU_Guide_EN.pdf)

## Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| UnsatisfiedLinkError / cannot load DLL | 64-bit JVM |
| Device in use | Scanmatik app still open |
| Timeout | Ignition off / no ISO15765 |
| Empty device list | Driver not installed |
