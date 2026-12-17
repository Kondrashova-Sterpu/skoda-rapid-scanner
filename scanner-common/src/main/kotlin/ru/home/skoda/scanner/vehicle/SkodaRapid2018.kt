package ru.home.skoda.scanner.vehicle

import ru.home.skoda.scanner.transport.EcUAddress
import ru.home.skoda.scanner.transport.Transport

/**
 * Skoda Rapid 2018 addressing notes (VAG MQB / older Rapid platform).
 *
 * Primary path: ISO 15765-4 on 11-bit CAN, engine physical 7E0/7E8.
 * VAG module IDs below are exploratory hints for ECU listing.
 */
val ENGINE_OBD = EcUAddress(
    name = "Engine (OBD)",
    txId = 0x7E0,
    rxId = 0x7E8,
    notes = "ISO15765 physical; Mode 01/03/04/09 + UDS 0x19/0x14/0x22",
)

val TRANSMISSION_OBD = EcUAddress(
    name = "Transmission (OBD)",
    txId = 0x7E1,
    rxId = 0x7E9,
    notes = "May NRC on some Rapid configs",
)

val VAG_UDS_PROBE_HINTS: List<EcUAddress> = listOf(
    ENGINE_OBD,
    TRANSMISSION_OBD,
    EcUAddress("ABS/ESP", 0x713, 0x77D, "VAG UDS — verify on vehicle"),
    EcUAddress("Airbag", 0x715, 0x77F, "VAG UDS — verify on vehicle"),
    EcUAddress("Gateway", 0x710, 0x77A, "VAG UDS — verify on vehicle"),
    EcUAddress("Instrument", 0x714, 0x77E, "VAG UDS — verify on vehicle"),
)

fun probeEcuPresent(transport: Transport, addr: EcUAddress, timeoutMs: Int = 300): Boolean {
    try {
        val resp = transport.request(byteArrayOf(0x3E, 0x00), addr.txId, addr.rxId, timeoutMs)
        if (resp.isNotEmpty() && (resp[0].toInt() and 0xFF) in listOf(0x7E, 0x7F)) return true
    } catch (_: Exception) {
    }
    return try {
        val resp = transport.request(byteArrayOf(0x01, 0x00), addr.txId, addr.rxId, timeoutMs)
        resp.isNotEmpty() && (resp[0].toInt() and 0xFF) in listOf(0x41, 0x7F)
    } catch (_: Exception) {
        false
    }
}

fun listEcus(
    transport: Transport,
    addresses: List<EcUAddress> = VAG_UDS_PROBE_HINTS,
): List<EcUAddress> = addresses.filter { probeEcuPresent(transport, it) }
