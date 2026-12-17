"""High-level diagnostic session facade for the GUI / CLI."""

from __future__ import annotations

from dataclasses import dataclass

from .j2534.discovery import J2534Device, discover_passthru_devices, prefer_scanmatik
from .protocols.obd import LiveParam, ObdClient, ObdDtc
from .protocols.uds import UdsClient, UdsDtc
from .transport.base import EcUAddress, Transport
from .transport.j2534_transport import J2534Transport
from .transport.mock import MockTransport
from .vehicle.skoda_rapid_2018 import ENGINE_OBD, list_ecus


@dataclass
class SessionInfo:
    mode: str  # "mock" | "j2534"
    device_name: str
    dll_path: str


class DiagnosticSession:
    def __init__(self) -> None:
        self.transport: Transport | None = None
        self.info: SessionInfo | None = None
        self.addr = ENGINE_OBD

    def connect_mock(self) -> SessionInfo:
        self.disconnect()
        t = MockTransport()
        t.connect()
        self.transport = t
        self.info = SessionInfo(mode="mock", device_name="Mock ECU", dll_path="")
        return self.info

    def connect_j2534(self, device: J2534Device | None = None) -> SessionInfo:
        self.disconnect()
        device = device or prefer_scanmatik()
        if device is None:
            raise RuntimeError("No J2534 device found — install Scanmatik driver")
        t = J2534Transport(device.function_library)
        t.connect()
        self.transport = t
        self.info = SessionInfo(
            mode="j2534",
            device_name=device.name,
            dll_path=device.function_library,
        )
        return self.info

    def disconnect(self) -> None:
        if self.transport is not None:
            try:
                self.transport.disconnect()
            except Exception:
                pass
        self.transport = None
        self.info = None

    @property
    def connected(self) -> bool:
        return self.transport is not None and self.transport.connected

    def _obd(self) -> ObdClient:
        assert self.transport is not None
        return ObdClient(self.transport, self.addr.tx_id, self.addr.rx_id)

    def _uds(self) -> UdsClient:
        assert self.transport is not None
        return UdsClient(self.transport, self.addr.tx_id, self.addr.rx_id)

    def list_devices(self) -> list[J2534Device]:
        return discover_passthru_devices()

    def list_ecus(self) -> list[EcUAddress]:
        assert self.transport is not None
        return list_ecus(self.transport)

    def read_obd_dtcs(self) -> list[ObdDtc]:
        return self._obd().read_stored_dtcs()

    def clear_obd_dtcs(self) -> None:
        self._obd().clear_dtcs()

    def read_uds_dtcs(self) -> list[UdsDtc]:
        return self._uds().read_dtcs_by_status_mask()

    def clear_uds_dtcs(self) -> None:
        self._uds().clear_dtcs()

    def read_live(self) -> list[LiveParam]:
        return self._obd().read_live_basics()

    def read_vin(self) -> str:
        try:
            return self._uds().read_vin()
        except Exception:
            return self._obd().read_vin()
