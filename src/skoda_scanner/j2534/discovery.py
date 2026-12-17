"""Discover registered J2534 PassThru libraries (Windows registry)."""

from __future__ import annotations

import os
import sys
from dataclasses import dataclass

from .constants import (
    DEFAULT_SCANMATIK_DLL,
    REGISTRY_PASSTHRU_0404,
    REGISTRY_PASSTHRU_0404_WOW,
)


@dataclass(frozen=True)
class J2534Device:
    name: str
    vendor: str
    function_library: str
    registry_key: str = ""

    @property
    def is_scanmatik(self) -> bool:
        blob = f"{self.name} {self.vendor} {self.function_library}".lower()
        return "scanmatik" in blob or "smj2534" in blob or "sm2" in blob


def discover_passthru_devices() -> list[J2534Device]:
    """List J2534 v04.04 devices from the Windows registry; empty on non-Windows."""
    if sys.platform != "win32":
        return _fallback_devices()

    devices: list[J2534Device] = []
    try:
        import winreg
    except ImportError:
        return _fallback_devices()

    for root_name in (REGISTRY_PASSTHRU_0404_WOW, REGISTRY_PASSTHRU_0404):
        try:
            root = winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, root_name)
        except OSError:
            continue
        i = 0
        while True:
            try:
                sub_name = winreg.EnumKey(root, i)
            except OSError:
                break
            i += 1
            try:
                sub = winreg.OpenKey(root, sub_name)
                name = _reg_str(sub, "Name") or sub_name
                vendor = _reg_str(sub, "Vendor") or ""
                dll = _reg_str(sub, "FunctionLibrary") or ""
                devices.append(
                    J2534Device(
                        name=name,
                        vendor=vendor,
                        function_library=dll,
                        registry_key=f"{root_name}\\{sub_name}",
                    )
                )
            except OSError:
                continue

    # Deduplicate by DLL path (case-insensitive)
    seen: set[str] = set()
    unique: list[J2534Device] = []
    for d in devices:
        key = d.function_library.lower()
        if key in seen:
            continue
        seen.add(key)
        unique.append(d)

    if not unique:
        return _fallback_devices()
    return unique


def prefer_scanmatik(devices: list[J2534Device] | None = None) -> J2534Device | None:
    devices = devices if devices is not None else discover_passthru_devices()
    for d in devices:
        if d.is_scanmatik:
            return d
    return devices[0] if devices else None


def _reg_str(key, value_name: str) -> str:
    import winreg

    try:
        value, _ = winreg.QueryValueEx(key, value_name)
        return str(value)
    except OSError:
        return ""


def _fallback_devices() -> list[J2534Device]:
    """Hint paths when registry is unavailable (Linux CI / docs)."""
    dll = DEFAULT_SCANMATIK_DLL
    if os.path.isfile(dll):
        return [
            J2534Device(
                name="Scanmatik - SM2 USB",
                vendor="Scanmatik",
                function_library=dll,
            )
        ]
    return [
        J2534Device(
            name="Scanmatik - SM2 USB (expected)",
            vendor="Scanmatik",
            function_library=dll,
        )
    ]
