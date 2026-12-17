# Skoda Rapid Scanner (Scanmatik-2 / J2534)

Origin: [stereksterina/skoda-rapid-scanner](https://origin.cursor.com/git/stereksterina/skoda-rapid-scanner.git)  
GitHub mirror: [Kondrashova-Sterpu/skoda-rapid-scanner](https://github.com/Kondrashova-Sterpu/skoda-rapid-scanner)

Windows MVP diagnostic mini-app for **Škoda Rapid 2018** via **Scanmatik SM2** PassThru.

## Stack

**Kotlin** with:

- `scanner-common` — OBD/UDS protocols, mock transport, session (Android-ready)
- `scanner-desktop` — **Compose Desktop** UI (JDK 21 x64) + bridge client
- `scanner-bridge` — **32-bit** helper: JNA → `smj2534.dll`, NDJSON over stdin/stdout

**Why Compose Desktop (not Swing):** path to Compose Multiplatform / Android later.

## What works (MVP)

| Feature | Status |
| --- | --- |
| Connect (Mock) | Done — no hardware / no bridge |
| Connect (J2534 Scanmatik) | Via 32-bit bridge + Scanmatik driver |
| List J2534 devices | Done (Windows registry via `reg query`) |
| List ECUs / VIN / DTC / live | Done |
| Coding / flashing | **Out of scope** |

## 32-bit DLL → bridge

`smj2534.dll` cannot load in a 64-bit JVM (`%1 is not a Win32 application`).  
Desktop stays on JDK 21 x64; bridge runs under **JDK 17 x86**. See [docs/bridge-32bit.md](docs/bridge-32bit.md).

## How to run (Windows)

Set env vars in **PowerShell** (not cmd.exe — `$env:…` is PowerShell syntax).

```powershell
# 1) Build bridge JAR (targets Java 17 bytecode; desktop stays on 21)
.\gradlew.bat :scanner-bridge:jar

# 2) Point at 32-bit java.exe (Adoptium/Temurin **x86** JDK 17)
$env:SKODA_BRIDGE_JAVA = "C:\Program Files (x86)\Eclipse Adoptium\jdk-17.0.13+11-hotspot\bin\java.exe"
$env:SKODA_BRIDGE_JAR  = "$PWD\scanner-bridge\build\libs\scanner-bridge-1.0.0.jar"

# 3) Desktop UI (JDK 21 x64 is fine)
.\gradlew.bat :scanner-desktop:run
# Mock connect  → no adapter
# J2534 connect → uses bridge + smj2534.dll
```

```bash
# Linux / CI — mock only
./gradlew :scanner-common:test :scanner-bridge:test
./gradlew :scanner-desktop:compileKotlin
```

Driver install: [docs/install-scanmatik.md](docs/install-scanmatik.md). Architecture: [ARCHITECTURE.md](ARCHITECTURE.md).

## Safety

- Ignition ON as required; record DTCs before clearing
- No coding, flashing, or immobilizer work
- Close the official Scanmatik app while using J2534
