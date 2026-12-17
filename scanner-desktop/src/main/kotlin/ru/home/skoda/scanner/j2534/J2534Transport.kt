package ru.home.skoda.scanner.j2534

import ru.home.skoda.scanner.bridge.BridgeClient
import ru.home.skoda.scanner.session.J2534TransportFactory
import ru.home.skoda.scanner.transport.Transport

/**
 * ISO15765 transport via the **32-bit** `scanner-bridge` process.
 *
 * The Compose Desktop app stays on JDK 21 x64; the bridge loads `smj2534.dll`.
 */
class J2534Transport(
    private val dllPath: String,
    private val baudrate: Int = 500_000,
    private val client: BridgeClient = BridgeClient(),
) : Transport {
    private var _connected = false
    private var txId = 0x7E0
    private var rxId = 0x7E8

    override val connected: Boolean get() = _connected

    override fun connect() {
        client.start()
        try {
            client.open(dllPath)
            client.connect(baudrate)
            txId = 0x7E0
            rxId = 0x7E8
            _connected = true
        } catch (e: Exception) {
            client.close()
            _connected = false
            throw e
        }
    }

    override fun disconnect() {
        try {
            client.bridgeClose()
        } catch (_: Exception) {
        }
        client.close()
        _connected = false
    }

    override fun request(
        payload: ByteArray,
        txId: Int,
        rxId: Int,
        timeoutMs: Int,
    ): ByteArray {
        check(_connected) { "J2534Transport not connected" }
        if (txId != this.txId || rxId != this.rxId) {
            client.filter(txId, rxId)
            this.txId = txId
            this.rxId = rxId
        }
        return client.request(payload, txId, rxId, timeoutMs)
    }

    companion object {
        val Factory = J2534TransportFactory { dll, baud ->
            J2534Transport(dll, if (baud <= 0) 500_000 else baud)
        }
    }
}
