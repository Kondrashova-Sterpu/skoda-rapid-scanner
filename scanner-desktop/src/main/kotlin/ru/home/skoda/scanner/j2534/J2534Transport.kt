package ru.home.skoda.scanner.j2534

import ru.home.skoda.scanner.session.J2534TransportFactory
import ru.home.skoda.scanner.transport.Transport

class J2534Transport(
    private val dllPath: String,
    private val baudrate: Int = 500_000,
) : Transport {
    private var pt: PassThru? = null
    private var txId = 0x7E0
    private var rxId = 0x7E8

    override val connected: Boolean
        get() = pt?.channelId != null

    override fun connect() {
        val p = PassThru(dllPath)
        p.open()
        try {
            p.connect(baudrate = baudrate)
            p.startIso15765FlowFilter(0x7E0, 0x7E8)
        } catch (e: Exception) {
            p.close()
            throw e
        }
        pt = p
    }

    override fun disconnect() {
        pt?.close()
        pt = null
    }

    override fun request(
        payload: ByteArray,
        txId: Int,
        rxId: Int,
        timeoutMs: Int,
    ): ByteArray {
        val p = pt ?: error("J2534Transport not connected")
        if (txId != this.txId || rxId != this.rxId) {
            p.stopFilter()
            p.startIso15765FlowFilter(txId, rxId)
            this.txId = txId
            this.rxId = rxId
        }
        p.write(payload, canId = txId, timeoutMs = timeoutMs)
        val reads = maxOf(1, timeoutMs / 50)
        repeat(reads) {
            for (data in p.read(timeoutMs = minOf(50, timeoutMs))) {
                if (data.size < 5) continue
                val msgId = ((data[0].toInt() and 0xFF) shl 24) or
                    ((data[1].toInt() and 0xFF) shl 16) or
                    ((data[2].toInt() and 0xFF) shl 8) or
                    (data[3].toInt() and 0xFF)
                if (msgId == rxId) return data.copyOfRange(4, data.size)
            }
        }
        error("no response from 0x${rxId.toString(16)} within ${timeoutMs} ms")
    }

    companion object {
        val Factory = J2534TransportFactory { dll, baud ->
            J2534Transport(dll, if (baud <= 0) 500_000 else baud)
        }
    }
}
