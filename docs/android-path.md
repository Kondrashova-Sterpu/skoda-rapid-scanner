# Android path (post-Windows MVP)

## Reality check

- **SAE J2534 PassThru is a Windows DLL API.** There is no useful way to ship `smj2534.dll` on Android.
- Scanmatik SM2/SM3 also advertise **USB / Bluetooth / Wi‑Fi** links for *Windows* PassThru via the configurator — that still ends in a J2534 DLL on a PC, not a phone.

## Options (research order)

1. **Vendor native / SDK**  
   Ask Scanmatik whether they publish an Android SDK, Wi‑Fi socket protocol, or partner API for SM2/SM3. If yes, wrap it and reuse this repo’s OBD/UDS layer (pure Python or port to Kotlin).

2. **Wi‑Fi protocol reverse-engineering**  
   Only if legally/ToS-permitted and documented: capture SM Wi‑Fi traffic between official software and adapter, identify framing (likely proprietary over TCP/UDP), then implement a minimal ISO-TP tunnel. Treat as a separate research spike; high effort, fragile across firmware.

3. **Phone UI + PC relay (pragmatic)**  
   Keep J2534 on Windows (this app as a headless service). Android app speaks HTTPS/WebSocket to the PC on the LAN. Same protocols module; only the transport changes. Good interim for “diagnose from the phone in the garage”.

4. **ELM327 / other Wi‑Fi OBD dongle on Android**  
   Different hardware — drops Scanmatik features but validates the UI/protocol stack quickly. Not the target VCI.

## Suggested Android stack (when ready)

- Kotlin + Jetpack Compose
- Shared protocol spec (OpenAPI or protobuf) with the Python service
- First vertical slice: connect status, VIN, DTC list, live RPM — mirroring MVP

## Out of scope reminders

- No flashing/coding from mobile either
- Do not embed vendor DLLs or cracked drivers
