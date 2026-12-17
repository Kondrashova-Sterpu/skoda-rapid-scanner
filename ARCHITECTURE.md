# Architecture — Skoda Rapid Scanner (Kotlin)

## Goals (v1)

Windows-first OBD/UDS reader for Škoda Rapid 2018 using Scanmatik-2 as SAE J2534 PassThru. No coding/flashing.

## Stack choice

| Layer | Choice | Why |
| --- | --- | --- |
| Language | Kotlin | JVM/Android continuity |
| UI | Compose Desktop (x64) | CMP/Android path; not Swing |
| VCI | 32-bit `scanner-bridge` + JNA | `smj2534.dll` is Win32-only |
| IPC | NDJSON stdin/stdout | Simple, debuggable, no named-pipe setup |
| Shared | `scanner-common` | Protocols without native deps |

## Layers

```
┌──────────────────────────────────────────────┐
│  Compose Desktop  (scanner-desktop, JDK x64) │
│  BridgeClient → spawns java32 -jar bridge    │
└──────────────────────┬───────────────────────┘
                       │ NDJSON lines
┌──────────────────────▼───────────────────────┐
│  scanner-bridge  (must run on JDK x86)       │
│  PassThru / JNA                              │
└──────────────────────┬───────────────────────┘
                       │
┌──────────────────────▼───────────────────────┐
│  Scanmatik smj2534.dll  ISO15765 @ 500 kbit  │
└──────────────────────────────────────────────┘

MockTransport stays inside scanner-common (no bridge).
```

## 32-bit constraint

Building the bridge JAR can use any JDK. **Running** it requires 32-bit `java.exe` (`SKODA_BRIDGE_JAVA`). Details: `docs/bridge-32bit.md`.

## Vehicle addressing

- Engine OBD: `7E0` / `7E8`
- VAG probe hints in `SkodaRapid2018.kt`

## Android (later)

Reuse `scanner-common`. J2534/bridge stay Windows-only. See `docs/android-path.md`.
