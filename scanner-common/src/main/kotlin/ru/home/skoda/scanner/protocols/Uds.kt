package ru.home.skoda.scanner.protocols

import ru.home.skoda.scanner.transport.Transport

data class UdsDtc(val code: String, val status: Int, val raw: ByteArray)

fun decodeUdsDtc(three: ByteArray): String {
    if (three.size < 3) return "?????"
    val a = three[0].toInt() and 0xFF
    val b = three[1].toInt() and 0xFF
    val c = three[2].toInt() and 0xFF
    val system = listOf("P", "C", "B", "U")[(a and 0xC0) shr 6]
    val digit1 = (a and 0x30) shr 4
    val digit2 = a and 0x0F
    return "$system$digit1${digit2.toString(16).uppercase()}" +
        b.toString(16).uppercase().padStart(2, '0') +
        c.toString(16).uppercase().padStart(2, '0')
}

/**
 * Basic UDS over ISO-TP.
 *
 * VAG note: many modules expect session 0x10 0x03 before advanced DIDs.
 * Engine OBD gateway (0x7E0/0x7E8) often answers 0x19/0x14/0x22 without security.
 * Do **not** implement 0x2E / 0x31 / 0x34 (coding/flashing — out of scope).
 */
class UdsClient(
    private val transport: Transport,
    private val txId: Int = 0x7E0,
    private val rxId: Int = 0x7E8,
) {
    private fun req(payload: ByteArray, timeoutMs: Int = 2000): ByteArray {
        val resp = transport.request(payload, txId, rxId, timeoutMs)
        if (resp.isNotEmpty() && (resp[0].toInt() and 0xFF) == 0x7F) {
            val nrc = if (resp.size > 2) resp[2].toInt() and 0xFF else -1
            error("UDS NRC 0x${nrc.toString(16)} for SID 0x${(payload[0].toInt() and 0xFF).toString(16)}")
        }
        return resp
    }

    fun diagnosticSessionControl(session: Int = 0x01): ByteArray =
        req(byteArrayOf(0x10, session.toByte()))

    fun readDataById(did: Int): ByteArray {
        val resp = req(
            byteArrayOf(0x22, ((did shr 8) and 0xFF).toByte(), (did and 0xFF).toByte()),
        )
        require(resp.size >= 3 && (resp[0].toInt() and 0xFF) == 0x62) {
            "unexpected 0x22 response: ${resp.toHex()}"
        }
        return resp.copyOfRange(3, resp.size)
    }

    fun readVin(): String =
        readDataById(0xF190).toString(Charsets.US_ASCII).trim('\u0000', ' ')

    fun readDtcsByStatusMask(statusMask: Int = 0xFF): List<UdsDtc> {
        val resp = req(byteArrayOf(0x19, 0x02, statusMask.toByte()))
        require(resp.size >= 3 && (resp[0].toInt() and 0xFF) == 0x59) {
            "unexpected 0x19 response: ${resp.toHex()}"
        }
        val body = resp.copyOfRange(3, resp.size)
        return (body.indices step 4).mapNotNull { i ->
            if (i + 4 > body.size) null
            else {
                val chunk = body.copyOfRange(i, i + 4)
                UdsDtc(decodeUdsDtc(chunk.copyOfRange(0, 3)), chunk[3].toInt() and 0xFF, chunk)
            }
        }
    }

    fun clearDtcs(group: Int = 0xFFFFFF) {
        val payload = byteArrayOf(
            0x14,
            ((group shr 16) and 0xFF).toByte(),
            ((group shr 8) and 0xFF).toByte(),
            (group and 0xFF).toByte(),
        )
        val resp = req(payload)
        require(resp.isNotEmpty() && (resp[0].toInt() and 0xFF) == 0x54) {
            "clear DTC failed: ${resp.toHex()}"
        }
    }
}
