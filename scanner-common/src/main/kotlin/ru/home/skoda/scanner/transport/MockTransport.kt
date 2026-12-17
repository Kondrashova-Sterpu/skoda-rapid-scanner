package ru.home.skoda.scanner.transport

/**
 * Software mock for development without Scanmatik hardware.
 * Responds to common OBD-II / UDS requests with Rapid-ish fixtures.
 */
class MockTransport : Transport {
    private var _connected = false
    private val dtcs = mutableListOf(0x030100, 0x042000)
    val vin: ByteArray = "TMBAG7NE5J0123456".toByteArray(Charsets.US_ASCII)

    override val connected: Boolean get() = _connected

    override fun connect() {
        _connected = true
    }

    override fun disconnect() {
        _connected = false
    }

    override fun request(
        payload: ByteArray,
        txId: Int,
        rxId: Int,
        timeoutMs: Int,
    ): ByteArray {
        check(_connected) { "MockTransport not connected" }
        if (payload.isEmpty()) return byteArrayOf()
        val sid = payload[0].toInt() and 0xFF

        when (sid) {
            0x01 -> if (payload.size >= 2) return mode01(payload[1].toInt() and 0xFF)
            0x03 -> return mode03()
            0x04 -> {
                dtcs.clear()
                return byteArrayOf(0x44)
            }
            0x09 -> if (payload.size >= 2 && (payload[1].toInt() and 0xFF) == 0x02) {
                return byteArrayOf(0x49, 0x02, 0x01) + vin
            }
            0x22 -> if (payload.size >= 3 &&
                (payload[1].toInt() and 0xFF) == 0xF1 &&
                (payload[2].toInt() and 0xFF) == 0x90
            ) {
                return byteArrayOf(0x62, 0xF1.toByte(), 0x90.toByte()) + vin
            }
            0x19 -> if (payload.size >= 2 && (payload[1].toInt() and 0xFF) == 0x02) {
                val mask = if (payload.size > 2) payload[2].toInt() and 0xFF else 0xFF
                val body = ArrayList<Byte>()
                body += 0x59
                body += 0x02
                body += mask.toByte()
                for (dtc in dtcs) {
                    body += ((dtc shr 16) and 0xFF).toByte()
                    body += ((dtc shr 8) and 0xFF).toByte()
                    body += (dtc and 0xFF).toByte()
                    body += 0x2F
                }
                return body.toByteArray()
            }
            0x14 -> {
                dtcs.clear()
                return byteArrayOf(0x54)
            }
            0x3E -> return byteArrayOf(0x7E, 0x00)
        }
        return byteArrayOf(0x7F, sid.toByte(), 0x11)
    }

    private fun mode01(pid: Int): ByteArray = when (pid) {
        0x00 -> hex("41 00 BE 3F A8 13")
        0x0C -> hex("41 0C 1F 40") // RPM 2000
        0x0D -> hex("41 0D 50") // 80 km/h
        0x05 -> hex("41 05 7B") // 83°C
        0x0B -> hex("41 0B 64") // 100 kPa
        0x11 -> hex("41 11 80") // ~50%
        0x0F -> hex("41 0F 3C") // 20°C
        else -> byteArrayOf(0x7F, 0x01, 0x12)
    }

    private fun mode03(): ByteArray {
        val pairs = dtcs.flatMap { dtc ->
            val pair = ((dtc shr 8) and 0xFFFF)
            listOf(((pair shr 8) and 0xFF).toByte(), (pair and 0xFF).toByte())
        }
        return byteArrayOf(0x43, dtcs.size.toByte()) + pairs
    }

    companion object {
        private fun hex(s: String): ByteArray =
            s.split(Regex("\\s+")).filter { it.isNotEmpty() }
                .map { it.toInt(16).toByte() }.toByteArray()
    }
}
