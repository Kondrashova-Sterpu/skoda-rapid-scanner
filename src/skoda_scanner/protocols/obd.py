"""OBD-II (SAE J1979) helpers over an ISO-TP transport."""

from __future__ import annotations

from dataclasses import dataclass

from ..transport.base import Transport


@dataclass
class LiveParam:
    pid: int
    name: str
    value: float
    unit: str
    raw: bytes


@dataclass
class ObdDtc:
    code: str
    raw: bytes


def decode_obd_dtc(pair: bytes) -> str:
    if len(pair) < 2:
        return "????"
    a, b = pair[0], pair[1]
    system = ["P", "C", "B", "U"][(a & 0xC0) >> 6]
    digit1 = (a & 0x30) >> 4
    digit2 = a & 0x0F
    return f"{system}{digit1}{digit2:X}{b:02X}"


def encode_rpm(raw: bytes) -> float:
    if len(raw) < 2:
        return 0.0
    return ((raw[0] << 8) | raw[1]) / 4.0


def encode_temp_c(raw: bytes) -> float:
    return float(raw[0] - 40) if raw else 0.0


def encode_percent(raw: bytes) -> float:
    return (raw[0] * 100.0) / 255.0 if raw else 0.0


class ObdClient:
    def __init__(self, transport: Transport, tx_id: int = 0x7E0, rx_id: int = 0x7E8):
        self.transport = transport
        self.tx_id = tx_id
        self.rx_id = rx_id

    def _req(self, payload: bytes, timeout_ms: int = 1000) -> bytes:
        return self.transport.request(
            payload, tx_id=self.tx_id, rx_id=self.rx_id, timeout_ms=timeout_ms
        )

    def read_pid(self, pid: int) -> bytes:
        resp = self._req(bytes([0x01, pid]))
        if not resp or resp[0] == 0x7F:
            raise RuntimeError(f"PID 0x{pid:02X} failed: {resp.hex()}")
        # 41 <pid> <data>
        if len(resp) < 2 or resp[0] != 0x41 or resp[1] != pid:
            raise RuntimeError(f"unexpected Mode01 response: {resp.hex()}")
        return resp[2:]

    def read_stored_dtcs(self) -> list[ObdDtc]:
        resp = self._req(bytes([0x03]))
        if not resp or resp[0] != 0x43:
            raise RuntimeError(f"Mode03 failed: {resp.hex() if resp else 'empty'}")
        count = resp[1] if len(resp) > 1 else 0
        data = resp[2:]
        out: list[ObdDtc] = []
        for i in range(count):
            pair = data[i * 2 : i * 2 + 2]
            if len(pair) < 2:
                break
            out.append(ObdDtc(code=decode_obd_dtc(pair), raw=pair))
        return out

    def clear_dtcs(self) -> None:
        resp = self._req(bytes([0x04]))
        if not resp or resp[0] != 0x44:
            raise RuntimeError(f"Mode04 failed: {resp.hex() if resp else 'empty'}")

    def read_vin(self) -> str:
        resp = self._req(bytes([0x09, 0x02]))
        if not resp or resp[0] != 0x49:
            raise RuntimeError(f"Mode09 failed: {resp.hex() if resp else 'empty'}")
        # 49 02 01 <VIN...>
        vin_bytes = resp[3:] if len(resp) > 3 else b""
        return vin_bytes.decode("ascii", errors="replace").strip("\x00 ")

    def read_live_basics(self) -> list[LiveParam]:
        specs = [
            (0x0C, "Engine RPM", "rpm", encode_rpm),
            (0x0D, "Vehicle speed", "km/h", lambda r: float(r[0])),
            (0x05, "Coolant temp", "°C", encode_temp_c),
            (0x0B, "MAP", "kPa", lambda r: float(r[0])),
            (0x11, "Throttle", "%", encode_percent),
            (0x0F, "Intake air temp", "°C", encode_temp_c),
        ]
        out: list[LiveParam] = []
        for pid, name, unit, decoder in specs:
            try:
                raw = self.read_pid(pid)
                out.append(
                    LiveParam(pid=pid, name=name, value=decoder(raw), unit=unit, raw=raw)
                )
            except Exception as exc:  # noqa: BLE001 — collect per-PID failures
                out.append(
                    LiveParam(pid=pid, name=f"{name} (err)", value=float("nan"), unit=unit, raw=str(exc).encode())
                )
        return out
