"""Software mock transport for development without Scanmatik hardware."""

from __future__ import annotations

from .base import Transport


class MockTransport(Transport):
    """Responds to common OBD-II / UDS requests with Skoda Rapid-ish fixtures."""

    def __init__(self) -> None:
        self._connected = False
        self._dtcs = [0x030100, 0x042000]  # P0301, P0420 as 3-byte UDS DTCs
        self.vin = b"TMBAG7NE5J0123456"  # fictional Rapid-shaped VIN

    def connect(self) -> None:
        self._connected = True

    def disconnect(self) -> None:
        self._connected = False

    @property
    def connected(self) -> bool:
        return self._connected

    def request(
        self,
        payload: bytes,
        *,
        tx_id: int = 0x7E0,
        rx_id: int = 0x7E8,
        timeout_ms: int = 1000,
    ) -> bytes:
        if not self._connected:
            raise RuntimeError("MockTransport not connected")
        if not payload:
            return b""

        sid = payload[0]

        # OBD Mode 01 — current data
        if sid == 0x01 and len(payload) >= 2:
            pid = payload[1]
            return self._mode01(pid)

        # OBD Mode 03 — stored DTCs
        if sid == 0x03:
            return self._mode03()

        # OBD Mode 04 — clear DTCs
        if sid == 0x04:
            self._dtcs.clear()
            return bytes([0x44])

        # OBD Mode 09 — vehicle info (VIN)
        if sid == 0x09 and len(payload) >= 2 and payload[1] == 0x02:
            # 49 02 01 + VIN
            return bytes([0x49, 0x02, 0x01]) + self.vin

        # UDS 0x22 ReadDataByIdentifier — F190 VIN
        if sid == 0x22 and payload[1:3] == b"\xF1\x90":
            return bytes([0x62, 0xF1, 0x90]) + self.vin

        # UDS 0x19 0x02 reportDTCByStatusMask
        if sid == 0x19 and len(payload) >= 2 and payload[1] == 0x02:
            status_mask = payload[2] if len(payload) > 2 else 0xFF
            body = bytearray([0x59, 0x02, status_mask])
            for dtc in self._dtcs:
                body.extend(dtc.to_bytes(3, "big"))
                body.append(0x2F)  # status byte (mock)
            return bytes(body)

        # UDS 0x14 clearDiagnosticInformation
        if sid == 0x14:
            self._dtcs.clear()
            return bytes([0x54])

        # UDS negative response: serviceNotSupported
        return bytes([0x7F, sid, 0x11])

    def _mode01(self, pid: int) -> bytes:
        # Positive response: 41 <pid> <data...>
        table = {
            0x00: bytes.fromhex("41 00 BE 3F A8 13"),  # supported PIDs 01-20
            0x0C: bytes.fromhex("41 0C 1F 40"),  # RPM = 0x1F40/4 = 2000
            0x0D: bytes.fromhex("41 0D 50"),  # speed 80 km/h
            0x05: bytes.fromhex("41 05 7B"),  # coolant 83°C (0x7B-40)
            0x0B: bytes.fromhex("41 0B 64"),  # MAP 100 kPa
            0x11: bytes.fromhex("41 11 80"),  # throttle 50%
            0x0F: bytes.fromhex("41 0F 3C"),  # IAT 20°C
        }
        return table.get(pid, bytes([0x7F, 0x01, 0x12]))

    def _mode03(self) -> bytes:
        # 43 <count> then DTC pairs
        pairs = b"".join(self._obd_dtc_pair(d) for d in self._dtcs)
        return bytes([0x43, len(self._dtcs)]) + pairs

    @staticmethod
    def _obd_dtc_pair(dtc_3byte: int) -> bytes:
        # Convert UDS 3-byte to OBD 2-byte (drop status nibble packing: use high 16)
        return ((dtc_3byte >> 8) & 0xFFFF).to_bytes(2, "big")
