package ru.home.skoda.scanner.j2534

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.Structure

/**
 * SAE J2534-1 PassThru (v04.04) via JNA.
 *
 * Scanmatik `smj2534.dll` is **32-bit**. This code lives in `scanner-bridge`,
 * which must be launched with a **32-bit** JRE. The 64-bit Compose app talks
 * to the bridge over stdin/stdout JSON — it never loads the DLL itself.
 */
interface PassThruLibrary : Library {
    fun PassThruOpen(pName: Pointer?, pDeviceID: IntByReference): Int
    fun PassThruClose(deviceID: Int): Int
    fun PassThruConnect(
        deviceID: Int,
        protocolID: Int,
        flags: Int,
        baudRate: Int,
        pChannelID: IntByReference,
    ): Int

    fun PassThruDisconnect(channelID: Int): Int
    fun PassThruReadMsgs(
        channelID: Int,
        pMsg: PASSTHRU_MSG,
        pNumMsgs: IntByReference,
        timeout: Int,
    ): Int

    fun PassThruWriteMsgs(
        channelID: Int,
        pMsg: PASSTHRU_MSG,
        pNumMsgs: IntByReference,
        timeout: Int,
    ): Int

    fun PassThruStartMsgFilter(
        channelID: Int,
        filterType: Int,
        pMaskMsg: PASSTHRU_MSG,
        pPatternMsg: PASSTHRU_MSG,
        pFlowControlMsg: PASSTHRU_MSG?,
        pFilterID: IntByReference,
    ): Int

    fun PassThruStopMsgFilter(channelID: Int, filterID: Int): Int
    fun PassThruGetLastError(pErrorDescription: ByteArray): Int

    companion object {
        fun load(dllPath: String): PassThruLibrary =
            Native.load(dllPath, PassThruLibrary::class.java)
    }
}

@Structure.FieldOrder(
    "ProtocolID", "RxStatus", "TxFlags", "Timestamp",
    "DataSize", "ExtraDataIndex", "Data",
)
open class PASSTHRU_MSG : Structure() {
    @JvmField var ProtocolID: Int = 0
    @JvmField var RxStatus: Int = 0
    @JvmField var TxFlags: Int = 0
    @JvmField var Timestamp: Int = 0
    @JvmField var DataSize: Int = 0
    @JvmField var ExtraDataIndex: Int = 0
    @JvmField var Data: ByteArray = ByteArray(4128)

    class ByReference : PASSTHRU_MSG(), Structure.ByReference
}

class PassThruError(val code: Int, detail: String = "") : RuntimeException(
    buildString {
        append("J2534 ")
        append(J2534Constants.ERROR_NAMES[code] ?: "UNKNOWN_0x${code.toString(16)}")
        append(" ($code)")
        if (detail.isNotBlank()) append(": $detail")
    },
)

class PassThru(dllPath: String) : AutoCloseable {
    private val lib: PassThruLibrary = try {
        PassThruLibrary.load(dllPath)
    } catch (e: UnsatisfiedLinkError) {
        throw PassThruError(
            0x07,
            "cannot load $dllPath (need 32-bit JVM for Scanmatik): ${e.message}",
        )
    } catch (e: Exception) {
        throw PassThruError(0x07, "cannot load $dllPath: ${e.message}")
    }

    var deviceId: Int? = null
        private set
    var channelId: Int? = null
        private set
    var filterId: Int? = null
        private set

    fun getLastError(): String {
        val buf = ByteArray(256)
        return try {
            lib.PassThruGetLastError(buf)
            buf.toString(Charsets.ISO_8859_1).trim { it <= ' ' || it == '\u0000' }
        } catch (_: Exception) {
            ""
        }
    }

    private fun check(code: Int) {
        if (code == J2534Constants.STATUS_NOERROR) return
        throw PassThruError(code, getLastError())
    }

    fun open() {
        val id = IntByReference()
        check(lib.PassThruOpen(null, id))
        deviceId = id.value
    }

    fun closeDevice() {
        channelId?.let {
            try {
                disconnect()
            } catch (_: PassThruError) {
            }
        }
        deviceId?.let { lib.PassThruClose(it) }
        deviceId = null
    }

    override fun close() = closeDevice()

    fun connect(
        protocolId: Int = J2534Constants.ISO15765,
        flags: Int = J2534Constants.CAN_ID_BOTH,
        baudrate: Int = 500_000,
    ) {
        val dev = deviceId ?: throw PassThruError(0x1A, "call open() first")
        val ch = IntByReference()
        check(lib.PassThruConnect(dev, protocolId, flags, baudrate, ch))
        channelId = ch.value
    }

    fun stopFilter() {
        filterId?.let { fid ->
            channelId?.let { lib.PassThruStopMsgFilter(it, fid) }
            filterId = null
        }
    }

    fun disconnect() {
        stopFilter()
        channelId?.let {
            check(lib.PassThruDisconnect(it))
            channelId = null
        }
    }

    fun startIso15765FlowFilter(
        txCanId: Int = 0x7E0,
        rxCanId: Int = 0x7E8,
        protocolId: Int = J2534Constants.ISO15765,
    ) {
        val ch = channelId ?: throw PassThruError(0x02, "not connected")
        fun msg(canId: Int): PASSTHRU_MSG = PASSTHRU_MSG().apply {
            ProtocolID = protocolId
            TxFlags = J2534Constants.ISO15765_FRAME_PAD
            DataSize = 4
            val bytes = canId.toBigEndian4()
            System.arraycopy(bytes, 0, Data, 0, 4)
        }
        val mask = PASSTHRU_MSG().apply {
            ProtocolID = protocolId
            TxFlags = J2534Constants.ISO15765_FRAME_PAD
            DataSize = 4
            Data[0] = 0xFF.toByte()
            Data[1] = 0xFF.toByte()
            Data[2] = 0xFF.toByte()
            Data[3] = 0xFF.toByte()
        }
        val pattern = msg(rxCanId)
        val flow = msg(txCanId)
        val fid = IntByReference()
        check(
            lib.PassThruStartMsgFilter(
                ch,
                J2534Constants.FLOW_CONTROL_FILTER,
                mask,
                pattern,
                flow,
                fid,
            ),
        )
        filterId = fid.value
    }

    fun write(payload: ByteArray, canId: Int = 0x7E0, timeoutMs: Int = 1000) {
        val ch = channelId ?: throw PassThruError(0x02, "not connected")
        val raw = canId.toBigEndian4() + payload
        val msg = PASSTHRU_MSG().apply {
            ProtocolID = J2534Constants.ISO15765
            TxFlags = J2534Constants.ISO15765_FRAME_PAD
            DataSize = raw.size
            System.arraycopy(raw, 0, Data, 0, raw.size)
        }
        val count = IntByReference(1)
        check(lib.PassThruWriteMsgs(ch, msg, count, timeoutMs))
    }

    fun read(maxMsgs: Int = 8, timeoutMs: Int = 1000): List<ByteArray> {
        val ch = channelId ?: throw PassThruError(0x02, "not connected")
        // JNA Structure arrays are awkward; read one message at a time for MVP
        val out = ArrayList<ByteArray>()
        repeat(maxMsgs) {
            val msg = PASSTHRU_MSG()
            val count = IntByReference(1)
            val code = lib.PassThruReadMsgs(ch, msg, count, if (it == 0) timeoutMs else 10)
            if (code !in listOf(
                    J2534Constants.STATUS_NOERROR,
                    J2534Constants.ERR_TIMEOUT,
                    J2534Constants.ERR_BUFFER_EMPTY,
                )
            ) {
                check(code)
            }
            if (count.value <= 0 || code != J2534Constants.STATUS_NOERROR) {
                if (it == 0 && code != J2534Constants.STATUS_NOERROR) return out
                return out
            }
            out += msg.Data.copyOf(msg.DataSize)
        }
        return out
    }
}

private fun Int.toBigEndian4(): ByteArray = byteArrayOf(
    ((this shr 24) and 0xFF).toByte(),
    ((this shr 16) and 0xFF).toByte(),
    ((this shr 8) and 0xFF).toByte(),
    (this and 0xFF).toByte(),
)
