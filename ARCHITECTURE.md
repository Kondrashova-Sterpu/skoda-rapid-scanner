# Architecture — Skoda Rapid Scanner (Kotlin)

## Goals (v1)

Windows-first OBD/UDS reader for Škoda Rapid 2018 using Scanmatik-2 as SAE J2534 PassThru. No coding/flashing.

## Stack choice

| Layer | Choice | Why |
| --- | --- | --- |
| Language | Kotlin | JVM/Android continuity; typed protocols |
| UI (Windows) | Compose Desktop | Path to Compose Multiplatform on Android; not Swing |
| Native VCI | JNA → `smj2534.dll` | Standard PassThru; same API as ctypes |
| Modules | `scanner-common` + `scanner-desktop` | Shared logic without JNA/UI for future Android |

## Layers

```
┌─────────────────────────────────────────┐
│  Compose Desktop (scanner-desktop)      │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  DiagnosticSession (scanner-common)     │
│  OBD-II + UDS (no 0x2E/0x31/0x34)       │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  Transport                              │
│   ├─ MockTransport (common)             │
│   └─ J2534Transport + JNA (desktop)     │
└─────────────────┬───────────────────────┘
                  │
┌─────────────────▼───────────────────────┐
│  Scanmatik smj2534.dll (32-bit J2534)   │
│  ISO15765 @ 500 kbit/s                  │
└─────────────────────────────────────────┘
```

## 32-bit constraint

`smj2534.dll` is 32-bit. Options:

1. 32-bit JDK 17+ for the whole desktop app (MVP)
2. Later: 32-bit bridge + 64-bit Compose UI over IPC

## Vehicle addressing

- Engine OBD: `7E0` / `7E8`
- Functional: `7DF`
- VAG UDS probe IDs in `SkodaRapid2018.kt` are hints — confirm on car

## Android (later)

J2534 stays Windows-only. Reuse `scanner-common`; add Android UI + Wi‑Fi/SDK or PC relay. See `docs/android-path.md`.
