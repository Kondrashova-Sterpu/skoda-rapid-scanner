# Skoda Rapid Scanner (Scanmatik-2 / J2534)

Origin: [stereksterina/skoda-rapid-scanner](https://origin.cursor.com/git/stereksterina/skoda-rapid-scanner.git)  
GitHub mirror: [Kondrashova-Sterpu/skoda-rapid-scanner](https://github.com/Kondrashova-Sterpu/skoda-rapid-scanner)

Windows MVP diagnostic mini-app for **Škoda Rapid 2018** via **Scanmatik SM2** PassThru.

## Stack

**Kotlin** with:

- `scanner-common` — OBD/UDS protocols, mock transport, session facade (no native deps; reusable for Android later)
- `scanner-desktop` — **Compose Desktop** UI + **JNA** J2534 PassThru

**Why Compose Desktop (not Swing):** closer path to Compose Multiplatform / Android UI later, while keeping Windows-first MVP. Shared logic stays in `scanner-common`.

> The earlier Python/Tkinter MVP was removed; Kotlin is the source of truth (see git history if needed).

## What works (MVP)

| Feature | Status |
| --- | --- |
| Connect (Mock) | Done — no hardware |
| Connect (J2534 Scanmatik) | Scaffolded — needs Windows + driver + **32-bit JVM** |
| List J2534 devices | Done (Windows registry via `reg query`) |
| List ECUs (address sweep) | Best-effort probe of known OBD/VAG IDs |
| Read / clear OBD DTCs | Done (Mode 03 / 04) |
| Read / clear UDS DTCs | Done (0x19 / 0x14) |
| Live engine params | Done (RPM, speed, coolant, MAP, throttle, IAT) |
| Coding / flashing | **Out of scope** |

## 32-bit DLL constraint

Scanmatik `smj2534.dll` is **32-bit**. A 64-bit JVM cannot load it via JNA.

- Prefer a **32-bit JDK 17+** on Windows for in-process J2534
- Or (future) a small 32-bit bridge process + 64-bit Compose UI
- Mock mode works on any JVM (including this Linux CI / 64-bit)

## Requirements

- JDK 21+ recommended (17+ OK; **32-bit** JDK required for real Scanmatik hardware)
- Windows 10/11 + Scanmatik SM2 J2534 driver from [scanmatik.ru](https://scanmatik.ru/) — see [docs/install-scanmatik.md](docs/install-scanmatik.md)
- Gradle Wrapper (`./gradlew`)

## How to run

```powershell
# Tests (mock — any OS)
.\gradlew.bat :scanner-common:test

# Desktop UI
.\gradlew.bat :scanner-desktop:run
```

```bash
./gradlew :scanner-common:test
./gradlew :scanner-desktop:run   # GUI; use Mock connect without adapter
```

If `gradle/wrapper/gradle-wrapper.jar` is missing (e.g. partial mirror), install Gradle 8.11+ and run `gradle wrapper`, or copy the jar from the Origin clone.

## Architecture / Android

See [ARCHITECTURE.md](ARCHITECTURE.md) and [docs/android-path.md](docs/android-path.md).

## Safety

- Ignition ON as required; record DTCs before clearing
- No coding, flashing, or immobilizer work
- Close the official Scanmatik app while using J2534
