"""Minimal UDS (ISO 14229) helpers — read/clear DTC & DID. No coding/flashing."""

from __future__ import annotations

from dataclasses import dataclass

from ..transport.base import Transport


@dataclass
class UdsDtc:
    code: str
    status: int
    raw: bytes


def decode_uds_dtc(three: bytes) -> str:
    """Decode 3-byte UDS DTC to OBD-style string (P0xxx / C0xxx / …)."""
    if len(three) < 3:
        return "?????"
    a, b, c = three[0], three[1], three[2]
    system = ["P", "C", "B", "U"][(a & 0xC0) >> 6]
    digit1 = (a & 0x30) >> 4
    digit2 = a & 0x0F
    return f"{system}{digit1}{digit2:X}{b:02X}{c:02X}"


class UdsClient:
    """
    Basic UDS over ISO-TP.

    VAG note: many modules expect a diagnostic session (0x10 0x03) and sometimes
    security access before advanced DIDs. For Skoda Rapid 2018 engine OBD gateway
    addresses (0x7E0/0x7E8), Mode 01/03/04 and UDS 0x19/0x14 often work without
    security. Do **not** use 0x2E/0x31/0x34 here (coding/flashing — out of scope).
    """

    def __init__(self, transport: Transport, tx_id: int = 0x7E0, rx_id: int = 0x7E8):
        self.transport = transport
        self.tx_id = tx_id
        self.rx_id = rx_id

    def _req(self, payload: bytes, timeout_ms: int = 2000) -> bytes:
        resp = self.transport.request(
            payload, tx_id=self.tx_id, rx_id=self.rx_id, timeout_ms=timeout_ms
        )
        if resp and resp[0] == 0x7F:
            nrc = resp[2] if len(resp) > 2 else -1
            raise RuntimeError(f"UDS NRC 0x{nrc:02X} for SID 0x{payload[0]:02X}")
        return resp

    def diagnostic_session_control(self, session: int = 0x01) -> bytes:
        """0x10 — defaultSession=0x01, extendedDiagnosticSession=0x03."""
        return self._req(bytes([0x10, session]))

    def read_data_by_id(self, did: int) -> bytes:
        """0x22 — ReadDataByIdentifier. Returns data bytes after 62 DID."""
        resp = self._req(bytes([0x22, (did >> 8) & 0xFF, did & 0xFF]))
        if len(resp) < 3 or resp[0] != 0x62:
            raise RuntimeError(f"unexpected 0x22 response: {resp.hex()}")
        return resp[3:]

    def read_vin(self) -> str:
        data = self.read_data_by_id(0xF190)
        return data.decode("ascii", errors="replace").strip("\x00 ")

    def read_dtcs_by_status_mask(self, status_mask: int = 0xFF) -> list[UdsDtc]:
        """0x19 0x02 reportDTCByStatusMask."""
        resp = self._req(bytes([0x19, 0x02, status_mask]))
        if len(resp) < 3 or resp[0] != 0x59:
            raise RuntimeError(f"unexpected 0x19 response: {resp.hex()}")
        body = resp[3:]
        out: list[UdsDtc] = []
        for i in range(0, len(body), 4):
            chunk = body[i : i + 4]
            if len(chunk) < 4:
                break
            out.append(
                UdsDtc(
                    code=decode_uds_dtc(chunk[:3]),
                    status=chunk[3],
                    raw=chunk,
                )
            )
        return out

    def clear_dtcs(self, group: int = 0xFFFFFF) -> None:
        """0x14 clearDiagnosticInformation — group 0xFFFFFF = all."""
        payload = bytes(
            [
                0x14,
                (group >> 16) & 0xFF,
                (group >> 8) & 0xFF,
                group & 0xFF,
            ]
        )
        resp = self._req(payload)
        if not resp or resp[0] != 0x54:
            raise RuntimeError(f"clear DTC failed: {resp.hex() if resp else 'empty'}")
