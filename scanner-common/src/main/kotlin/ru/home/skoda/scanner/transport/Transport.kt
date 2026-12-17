package ru.home.skoda.scanner.transport

data class EcUAddress(
    val name: String,
    val txId: Int,
    val rxId: Int,
    val notes: String = "",
)

interface Transport {
    val connected: Boolean
    fun connect()
    fun disconnect()

    /** Send diagnostic payload (without CAN ID) and return response payload. */
    fun request(
        payload: ByteArray,
        txId: Int = 0x7E0,
        rxId: Int = 0x7E8,
        timeoutMs: Int = 1000,
    ): ByteArray
}
