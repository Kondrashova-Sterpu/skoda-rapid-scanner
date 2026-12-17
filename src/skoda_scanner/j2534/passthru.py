"""ctypes wrapper for SAE J2534-1 PassThru (v04.04).

Important: Scanmatik ``smj2534.dll`` is **32-bit**. Load it only from a
32-bit Python process on Windows. A 64-bit process cannot LoadLibrary it.
"""

from __future__ import annotations

import ctypes
import sys
from ctypes import (
    POINTER,
    Structure,
    byref,
    c_char,
    c_char_p,
    c_ulong,
    create_string_buffer,
)
from dataclasses import dataclass

from . import constants as C


class PassThruError(RuntimeError):
    def __init__(self, code: int, detail: str = ""):
        name = C.ERROR_NAMES.get(code, f"UNKNOWN_0x{code:02X}")
        msg = f"J2534 {name} ({code})"
        if detail:
            msg = f"{msg}: {detail}"
        super().__init__(msg)
        self.code = code


class PASSTHRU_MSG(Structure):
    _fields_ = [
        ("ProtocolID", c_ulong),
        ("RxStatus", c_ulong),
        ("TxFlags", c_ulong),
        ("Timestamp", c_ulong),
        ("DataSize", c_ulong),
        ("ExtraDataIndex", c_ulong),
        ("Data", c_char * 4128),
    ]


@dataclass
class PassThruMessage:
    protocol_id: int
    data: bytes
    tx_flags: int = 0
    rx_status: int = 0
    timestamp: int = 0


class PassThru:
    """Thin ctypes binding around a J2534 FunctionLibrary DLL."""

    def __init__(self, dll_path: str):
        if sys.platform != "win32":
            raise PassThruError(
                C.ERR_NOT_SUPPORTED,
                "PassThru DLL loading is Windows-only; use MockTransport on other OS",
            )
        self.dll_path = dll_path
        try:
            self._dll = ctypes.WinDLL(dll_path)
        except OSError as exc:
            raise PassThruError(
                C.ERR_FAILED,
                f"cannot load {dll_path!r} (need 32-bit Python for Scanmatik): {exc}",
            ) from exc
        self._bind()
        self.device_id: int | None = None
        self.channel_id: int | None = None
        self._filter_id: int | None = None

    def _bind(self) -> None:
        d = self._dll
        d.PassThruOpen.argtypes = [c_char_p, POINTER(c_ulong)]
        d.PassThruOpen.restype = c_ulong
        d.PassThruClose.argtypes = [c_ulong]
        d.PassThruClose.restype = c_ulong
        d.PassThruConnect.argtypes = [
            c_ulong,
            c_ulong,
            c_ulong,
            c_ulong,
            POINTER(c_ulong),
        ]
        d.PassThruConnect.restype = c_ulong
        d.PassThruDisconnect.argtypes = [c_ulong]
        d.PassThruDisconnect.restype = c_ulong
        d.PassThruReadMsgs.argtypes = [
            c_ulong,
            POINTER(PASSTHRU_MSG),
            POINTER(c_ulong),
            c_ulong,
        ]
        d.PassThruReadMsgs.restype = c_ulong
        d.PassThruWriteMsgs.argtypes = [
            c_ulong,
            POINTER(PASSTHRU_MSG),
            POINTER(c_ulong),
            c_ulong,
        ]
        d.PassThruWriteMsgs.restype = c_ulong
        d.PassThruStartMsgFilter.argtypes = [
            c_ulong,
            c_ulong,
            POINTER(PASSTHRU_MSG),
            POINTER(PASSTHRU_MSG),
            POINTER(PASSTHRU_MSG),
            POINTER(c_ulong),
        ]
        d.PassThruStartMsgFilter.restype = c_ulong
        d.PassThruStopMsgFilter.argtypes = [c_ulong, c_ulong]
        d.PassThruStopMsgFilter.restype = c_ulong
        d.PassThruGetLastError.argtypes = [c_char_p]
        d.PassThruGetLastError.restype = c_ulong

    def _check(self, code: int) -> None:
        if code == C.STATUS_NOERROR:
            return
        detail = self.get_last_error()
        raise PassThruError(code, detail)

    def get_last_error(self) -> str:
        buf = create_string_buffer(256)
        try:
            self._dll.PassThruGetLastError(buf)
            return buf.value.decode("latin-1", errors="replace").strip()
        except Exception:
            return ""

    def open(self) -> None:
        device_id = c_ulong(0)
        self._check(self._dll.PassThruOpen(None, byref(device_id)))
        self.device_id = device_id.value

    def close(self) -> None:
        if self.channel_id is not None:
            try:
                self.disconnect()
            except PassThruError:
                pass
        if self.device_id is not None:
            self._dll.PassThruClose(c_ulong(self.device_id))
            self.device_id = None

    def connect(
        self,
        protocol_id: int = C.ISO15765,
        flags: int = C.CAN_ID_BOTH,
        baudrate: int = 500_000,
    ) -> None:
        if self.device_id is None:
            raise PassThruError(C.ERR_INVALID_DEVICE_ID, "call open() first")
        channel_id = c_ulong(0)
        self._check(
            self._dll.PassThruConnect(
                c_ulong(self.device_id),
                c_ulong(protocol_id),
                c_ulong(flags),
                c_ulong(baudrate),
                byref(channel_id),
            )
        )
        self.channel_id = channel_id.value

    def disconnect(self) -> None:
        if self._filter_id is not None and self.channel_id is not None:
            self._dll.PassThruStopMsgFilter(
                c_ulong(self.channel_id), c_ulong(self._filter_id)
            )
            self._filter_id = None
        if self.channel_id is not None:
            self._check(self._dll.PassThruDisconnect(c_ulong(self.channel_id)))
            self.channel_id = None

    def start_iso15765_flow_filter(
        self,
        tx_can_id: int = 0x7E0,
        rx_can_id: int = 0x7E8,
        protocol_id: int = C.ISO15765,
    ) -> None:
        """Install FLOW_CONTROL_FILTER for standard OBD functional/physical pair."""
        if self.channel_id is None:
            raise PassThruError(C.ERR_INVALID_CHANNEL_ID, "not connected")

        mask = PASSTHRU_MSG()
        pattern = PASSTHRU_MSG()
        flow = PASSTHRU_MSG()
        for msg in (mask, pattern, flow):
            msg.ProtocolID = protocol_id
            msg.TxFlags = C.ISO15765_FRAME_PAD
            msg.DataSize = 4

        # Match 11-bit CAN ID in the first 4 bytes (big-endian style used by many stacks)
        mask.Data[0:4] = b"\xFF\xFF\xFF\xFF"
        pattern.Data[0:4] = rx_can_id.to_bytes(4, "big")
        flow.Data[0:4] = tx_can_id.to_bytes(4, "big")

        filter_id = c_ulong(0)
        self._check(
            self._dll.PassThruStartMsgFilter(
                c_ulong(self.channel_id),
                c_ulong(C.FLOW_CONTROL_FILTER),
                byref(mask),
                byref(pattern),
                byref(flow),
                byref(filter_id),
            )
        )
        self._filter_id = filter_id.value

    def write(
        self,
        payload: bytes,
        *,
        can_id: int = 0x7E0,
        protocol_id: int = C.ISO15765,
        timeout_ms: int = 1000,
    ) -> None:
        if self.channel_id is None:
            raise PassThruError(C.ERR_INVALID_CHANNEL_ID, "not connected")
        msg = PASSTHRU_MSG()
        msg.ProtocolID = protocol_id
        msg.TxFlags = C.ISO15765_FRAME_PAD
        raw = can_id.to_bytes(4, "big") + payload
        msg.DataSize = len(raw)
        msg.Data[0 : len(raw)] = raw
        count = c_ulong(1)
        self._check(
            self._dll.PassThruWriteMsgs(
                c_ulong(self.channel_id),
                byref(msg),
                byref(count),
                c_ulong(timeout_ms),
            )
        )

    def read(
        self,
        *,
        max_msgs: int = 8,
        timeout_ms: int = 1000,
    ) -> list[PassThruMessage]:
        if self.channel_id is None:
            raise PassThruError(C.ERR_INVALID_CHANNEL_ID, "not connected")
        msgs = (PASSTHRU_MSG * max_msgs)()
        count = c_ulong(max_msgs)
        code = self._dll.PassThruReadMsgs(
            c_ulong(self.channel_id),
            msgs,
            byref(count),
            c_ulong(timeout_ms),
        )
        if code not in (C.STATUS_NOERROR, C.ERR_TIMEOUT, C.ERR_BUFFER_EMPTY):
            self._check(code)
        out: list[PassThruMessage] = []
        for i in range(count.value):
            m = msgs[i]
            out.append(
                PassThruMessage(
                    protocol_id=m.ProtocolID,
                    data=bytes(m.Data[: m.DataSize]),
                    tx_flags=m.TxFlags,
                    rx_status=m.RxStatus,
                    timestamp=m.Timestamp,
                )
            )
        return out

    def __enter__(self) -> "PassThru":
        self.open()
        return self

    def __exit__(self, *exc) -> None:
        self.close()
