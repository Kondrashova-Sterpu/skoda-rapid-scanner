"""Skoda Rapid 2018 addressing notes (VAG MQB / older Rapid platform).

Rapid 2018 typically exposes the powertrain OBD gateway on standard 11-bit
ISO15765 IDs. Deeper module diagnostics use VAG TP2.0 (older) or UDS on
module-specific CAN IDs / DoIP on newer MQB — Scanmatik J2534 ISO15765 covers
the OBD path; full VAG gateway routing is a later milestone.
"""

from __future__ import annotations

from ..transport.base import EcUAddress

# Standard OBD-II functional broadcast / physical engine
ENGINE_OBD = EcUAddress(
    name="Engine (OBD)",
    tx_id=0x7E0,
    rx_id=0x7E8,
    notes="ISO15765 physical addressing; Mode 01/03/04/09 + UDS 0x19/0x14/0x22",
)

TRANSMISSION_OBD = EcUAddress(
    name="Transmission (OBD)",
    tx_id=0x7E1,
    rx_id=0x7E9,
    notes="Present if TCM supports OBD; may NRC on some Rapid configs",
)

# Functional OBD broadcast (request only; responses come from physical IDs)
OBD_FUNCTIONAL_TX = 0x7DF

# Common VAG UDS module IDs seen on MQB-ish cars (exploratory — not all Rapid)
# These are hints for a future "list ECUs" sweep; many need extended session.
VAG_UDS_PROBE_HINTS: list[EcUAddress] = [
    ENGINE_OBD,
    TRANSMISSION_OBD,
    EcUAddress("ABS/ESP", 0x713, 0x77D, "VAG UDS — verify on vehicle"),
    EcUAddress("Airbag", 0x715, 0x77F, "VAG UDS — verify on vehicle"),
    EcUAddress("Gateway", 0x710, 0x77A, "VAG UDS — verify on vehicle"),
    EcUAddress("Instrument", 0x714, 0x77E, "VAG UDS — verify on vehicle"),
]


def probe_ecu_present(transport, addr: EcUAddress, timeout_ms: int = 300) -> bool:
    """Best-effort presence check via UDS TesterPresent or OBD Mode01 PID00."""
    try:
        # TesterPresent (0x3E 0x00) — many UDS ECUs answer 7E 00
        resp = transport.request(
            bytes([0x3E, 0x00]),
            tx_id=addr.tx_id,
            rx_id=addr.rx_id,
            timeout_ms=timeout_ms,
        )
        if resp and resp[0] in (0x7E, 0x7F):
            return True
    except Exception:
        pass
    try:
        resp = transport.request(
            bytes([0x01, 0x00]),
            tx_id=addr.tx_id,
            rx_id=addr.rx_id,
            timeout_ms=timeout_ms,
        )
        return bool(resp) and resp[0] in (0x41, 0x7F)
    except Exception:
        return False


def list_ecus(transport, addresses: list[EcUAddress] | None = None) -> list[EcUAddress]:
    """Sweep known addresses; returns those that respond."""
    addrs = addresses or VAG_UDS_PROBE_HINTS
    found: list[EcUAddress] = []
    for addr in addrs:
        if probe_ecu_present(transport, addr):
            found.append(addr)
    return found
