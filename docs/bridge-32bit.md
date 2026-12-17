# 32-bit J2534 bridge (Windows)

## Why

Scanmatik `smj2534.dll` is a **32-bit** DLL. A **64-bit** JDK 21 Compose app cannot load it (`%1 is not a Win32 application`).

```
┌────────────────────────────┐     NDJSON stdin/stdout     ┌──────────────────────────┐
│ scanner-desktop (JDK 21 x64)│ ──────────────────────────► │ scanner-bridge (JDK 17 x86)│
│ Compose UI + BridgeClient  │ ◄────────────────────────── │ JNA → smj2534.dll         │
└────────────────────────────┘                             └──────────────────────────┘
```

Mock transport stays in-process and does **not** need the bridge.

## Build (any JDK)

From the repo root:

```powershell
.\gradlew.bat :scanner-bridge:jar
# → scanner-bridge\build\libs\scanner-bridge-1.0.0.jar
```

The JAR bytecode is bitness-agnostic; only the **runtime** JVM must be 32-bit.

## Install 32-bit JDK 17

1. Download **Windows x86** (not x64) JDK 17 — e.g. Eclipse Temurin / Adoptium “x86”.
2. Install under `C:\Program Files (x86)\…`.
3. Verify:

```powershell
& "C:\Program Files (x86)\Eclipse Adoptium\jdk-17.x.x-hotspot\bin\java.exe" -version
# Look for "32-Bit" / x86 in the output (or sun.arch.data.model=32)
```

## Point the desktop app at the bridge

```powershell
$env:SKODA_BRIDGE_JAVA = "C:\Program Files (x86)\Eclipse Adoptium\jdk-17.0.13+11-hotspot\bin\java.exe"
$env:SKODA_BRIDGE_JAR  = "$PWD\scanner-bridge\build\libs\scanner-bridge-1.0.0.jar"

.\gradlew.bat :scanner-desktop:run
# then: J2534 connect
```

Optional JVM system properties (same meaning):

- `-Dskoda.bridge.java=…\java.exe`
- `-Dskoda.bridge.jar=…\scanner-bridge-1.0.0.jar`

## Manual bridge smoke test

```powershell
$java32 = $env:SKODA_BRIDGE_JAVA
& $java32 -jar .\scanner-bridge\build\libs\scanner-bridge-1.0.0.jar
# type (then Enter):
{"id":1,"cmd":"ping"}
# expect: {"id":1,"ok":true,"bitness":"32"}
```

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| `%1 is not a Win32 application` in the **desktop** process | You are still loading the DLL in-process — use this bridge path (current code). |
| Bridge says JVM is 64-bit | `SKODA_BRIDGE_JAVA` points at x64 `java.exe`. |
| Bridge JAR not found | Run `:scanner-bridge:jar` or set `SKODA_BRIDGE_JAR`. |
| Device in use | Close Scanmatik diagnostic app. |
