"""Transport abstraction for diagnostic request/response."""

from __future__ import annotations

from abc import ABC, abstractmethod
from dataclasses import dataclass


@dataclass(frozen=True)
class EcUAddress:
    """ISO-TP addressing for one ECU."""

    name: str
    tx_id: int  # tester -> ECU
    rx_id: int  # ECU -> tester
    notes: str = ""


class Transport(ABC):
    @abstractmethod
    def connect(self) -> None: ...

    @abstractmethod
    def disconnect(self) -> None: ...

    @abstractmethod
    def request(
        self,
        payload: bytes,
        *,
        tx_id: int = 0x7E0,
        rx_id: int = 0x7E8,
        timeout_ms: int = 1000,
    ) -> bytes:
        """Send diagnostic payload (without CAN ID) and return response payload."""

    @property
    @abstractmethod
    def connected(self) -> bool: ...
