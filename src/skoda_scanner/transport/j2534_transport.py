"""ISO15765 transport over a real J2534 PassThru device."""

from __future__ import annotations

from ..j2534 import PassThru, PassThruError
from ..j2534 import constants as C
from .base import Transport


class J2534Transport(Transport):
    def __init__(self, dll_path: str, baudrate: int = 500_000):
        self.dll_path = dll_path
        self.baudrate = baudrate
        self._pt: PassThru | None = None
        self._tx_id = 0x7E0
        self._rx_id = 0x7E8

    @property
    def connected(self) -> bool:
        return self._pt is not None and self._pt.channel_id is not None

    def connect(self) -> None:
        pt = PassThru(self.dll_path)
        pt.open()
        try:
            pt.connect(protocol_id=C.ISO15765, flags=C.CAN_ID_BOTH, baudrate=self.baudrate)
            pt.start_iso15765_flow_filter(tx_can_id=0x7E0, rx_can_id=0x7E8)
        except PassThruError:
            pt.close()
            raise
        self._pt = pt

    def disconnect(self) -> None:
        if self._pt is not None:
            self._pt.close()
            self._pt = None

    def request(
        self,
        payload: bytes,
        *,
        tx_id: int = 0x7E0,
        rx_id: int = 0x7E8,
        timeout_ms: int = 1000,
    ) -> bytes:
        if self._pt is None:
            raise RuntimeError("J2534Transport not connected")

        # Re-bind flow filter if addressing changed
        if (tx_id, rx_id) != (self._tx_id, self._rx_id):
            if self._pt._filter_id is not None:
                self._pt._dll.PassThruStopMsgFilter(
                    self._pt.channel_id, self._pt._filter_id
                )
                self._pt._filter_id = None
            self._pt.start_iso15765_flow_filter(tx_can_id=tx_id, rx_can_id=rx_id)
            self._tx_id, self._rx_id = tx_id, rx_id

        self._pt.write(payload, can_id=tx_id, timeout_ms=timeout_ms)
        # Read until payload response or timeout
        deadline_reads = max(1, timeout_ms // 50)
        for _ in range(deadline_reads):
            for msg in self._pt.read(timeout_ms=min(50, timeout_ms)):
                data = msg.data
                if len(data) < 5:
                    continue
                msg_id = int.from_bytes(data[0:4], "big")
                if msg_id != rx_id:
                    continue
                return data[4:]
        raise TimeoutError(f"no response from 0x{rx_id:03X} within {timeout_ms} ms")
