# Architecture — Skoda Rapid Scanner

## Goals (v1)

Windows-first OBD/UDS reader for Škoda Rapid 2018 using Scanmatik-2 as a SAE J2534 PassThru VCI. No coding, flashing, or security-access workflows.

## Why Python

- Fast scaffold for ctypes PassThru + Tkinter UI
- Mock transport runs on Linux (this cloud agent) without hardware
- Same protocol code can later sit behind a C#/C++ 32-bit bridge process if 64-bit GUI is preferred

C# remains a good v2 option for a single 32-bit WinForms/WPF binary that loads `smj2534.dll` in-process.

## Layers

```
┌─────────────────────────────────────────┐
│  GUI (Tkinter) / CLI facade             │
│  skoda_scanner.gui / session            │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  Protocols: OBD-II (J1979) + UDS 14229  │
│  (read/clear DTC, live PIDs, DID F190)  │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  Transport ABC                          │
│   ├─ MockTransport (fixtures)           │
│   └─ J2534Transport → PassThru ctypes   │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  Scanmatik smj2534.dll (32-bit J2534)   │
│  ISO15765 @ 500 kbit/s                  │
└─────────────────────────────────────────┘
```

## Vehicle addressing (Rapid 2018)

- Primary path: **ISO 15765-4** on 11-bit CAN, engine physical `7E0`/`7E8`, functional `7DF`
- UDS services used: `0x10` (optional), `0x22`, `0x19`, `0x14`, `0x3E`
- OBD modes used: `01`, `03`, `04`, `09`
- VAG module IDs in `vehicle/skoda_rapid_2018.py` are **hints** for ECU listing; real Rapid layouts vary (MQB vs older Rapid). Confirm on the car; deeper VAG gateway routing / TP2.0 is future work
- **Not implemented:** `0x2E` write DID, `0x31` routine, `0x34`/`0x36`/`0x37` download (flash)

## Bit-width constraint

Scanmatik registers a **32-bit** `FunctionLibrary`. Options:

1. Run the whole app under 32-bit Python (MVP default)
2. Later: small 32-bit bridge (`smbridge`-style) + 64-bit GUI over stdin/stdout JSON

## Android (later)

J2534 is Windows-centric. Android needs either:

- Scanmatik Wi‑Fi/BT vendor protocol or SDK (research; see `docs/android-path.md`)
- Or a Windows/Linux relay that exposes ISO-TP over TCP to a phone UI

Do not expect to load `smj2534.dll` on Android.
