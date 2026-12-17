package ru.home.skoda.scanner.session

import ru.home.skoda.scanner.protocols.LiveParam
import ru.home.skoda.scanner.protocols.ObdClient
import ru.home.skoda.scanner.protocols.ObdDtc
import ru.home.skoda.scanner.protocols.UdsClient
import ru.home.skoda.scanner.protocols.UdsDtc
import ru.home.skoda.scanner.transport.EcUAddress
import ru.home.skoda.scanner.transport.MockTransport
import ru.home.skoda.scanner.transport.Transport
import ru.home.skoda.scanner.vehicle.ENGINE_OBD
import ru.home.skoda.scanner.vehicle.listEcus as probeListEcus

data class SessionInfo(
    val mode: String, // "mock" | "j2534"
    val deviceName: String,
    val dllPath: String,
)

data class J2534DeviceInfo(
    val name: String,
    val vendor: String,
    val functionLibrary: String,
    val isScanmatik: Boolean = false,
)

/**
 * Factory for real J2534 transport — provided by the desktop module (JNA).
 * Common module stays free of native deps so Android can reuse protocols later.
 */
fun interface J2534TransportFactory {
    fun create(dllPath: String, baudrate: Int): Transport
}

fun interface J2534DeviceDiscovery {
    fun discover(): List<J2534DeviceInfo>
}

class DiagnosticSession(
    private val j2534Factory: J2534TransportFactory? = null,
    private val discovery: J2534DeviceDiscovery? = null,
) {
    var transport: Transport? = null
        private set
    var info: SessionInfo? = null
        private set
    var addr: EcUAddress = ENGINE_OBD

    val connected: Boolean get() = transport?.connected == true

    fun connectMock(): SessionInfo {
        disconnect()
        val t = MockTransport()
        t.connect()
        transport = t
        return SessionInfo("mock", "Mock ECU", "").also { info = it }
    }

    fun connectJ2534(device: J2534DeviceInfo? = null): SessionInfo {
        val factory = j2534Factory ?: error("J2534 factory not available on this platform")
        val disc = discovery ?: error("J2534 discovery not available on this platform")
        disconnect()
        val chosen = device ?: disc.discover().firstOrNull { it.isScanmatik }
            ?: disc.discover().firstOrNull()
            ?: error("No J2534 device found — install Scanmatik driver")
        val t = factory.create(chosen.functionLibrary, 500_000)
        t.connect()
        transport = t
        return SessionInfo("j2534", chosen.name, chosen.functionLibrary).also { info = it }
    }

    fun disconnect() {
        try {
            transport?.disconnect()
        } catch (_: Exception) {
        }
        transport = null
        info = null
    }

    fun listDevices(): List<J2534DeviceInfo> = discovery?.discover() ?: emptyList()

    fun listEcus(): List<EcUAddress> {
        val t = transport ?: error("not connected")
        return probeListEcus(t)
    }

    fun readObdDtcs(): List<ObdDtc> = obd().readStoredDtcs()
    fun clearObdDtcs() = obd().clearDtcs()
    fun readUdsDtcs(): List<UdsDtc> = uds().readDtcsByStatusMask()
    fun clearUdsDtcs() = uds().clearDtcs()
    fun readLive(): List<LiveParam> = obd().readLiveBasics()

    fun readVin(): String = try {
        uds().readVin()
    } catch (_: Exception) {
        obd().readVin()
    }

    private fun obd() = ObdClient(requireNotNull(transport), addr.txId, addr.rxId)
    private fun uds() = UdsClient(requireNotNull(transport), addr.txId, addr.rxId)
}
