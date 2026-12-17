# Android path (post-Windows MVP)

## Reality check

- **J2534 is a Windows DLL API** — do not expect `smj2534.dll` on Android.
- Scanmatik Wi‑Fi/BT PassThru links configured on Windows still end in a PC DLL.

## Plan with this Kotlin layout

1. Keep protocols/session in `scanner-common` (already free of JNA).
2. Add an `scanner-android` (Compose Multiplatform) module later that talks to:
   - vendor SDK / Wi‑Fi protocol if documented, or
   - a PC relay exposing ISO-TP over the LAN (pragmatic).
3. First mobile slice: VIN, DTC list, live RPM — same session API.

## Out of scope

Flashing/coding from mobile; embedding vendor DLLs.
