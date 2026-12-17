package ru.home.skoda.scanner.protocols

import ru.home.skoda.scanner.transport.Transport
import kotlin.math.round

data class LiveParam(
    val pid: Int,
    val name: String,
    val value: Double,
    val unit: String,
    val raw: ByteArray,
)

data class ObdDtc(val code: String, val raw: ByteArray)

fun decodeObdDtc(pair: ByteArray): String {
    if (pair.size < 2) return "????"
    val a = pair[0].toInt() and 0xFF
    val b = pair[1].toInt() and 0xFF
    val system = listOf("P", "C", "B", "U")[(a and 0xC0) shr 6]
    val digit1 = (a and 0x30) shr 4
    val digit2 = a and 0x0F
    return "$system$digit1${digit2.toString(16).uppercase()}${b.toString(16).uppercase().padStart(2, '0')}"
}

class ObdClient(
    private val transport: Transport,
    private val txId: Int = 0x7E0,
    private val rxId: Int = 0x7E8,
) {
    private fun req(payload: ByteArray, timeoutMs: Int = 1000): ByteArray =
        transport.request(payload, txId, rxId, timeoutMs)

    fun readPid(pid: Int): ByteArray {
        val resp = req(byteArrayOf(0x01, pid.toByte()))
        require(resp.isNotEmpty() && (resp[0].toInt() and 0xFF) != 0x7F) {
            "PID 0x${pid.toString(16)} failed: ${resp.toHex()}"
        }
        require(resp.size >= 2 && (resp[0].toInt() and 0xFF) == 0x41 && (resp[1].toInt() and 0xFF) == pid) {
            "unexpected Mode01 response: ${resp.toHex()}"
        }
        return resp.copyOfRange(2, resp.size)
    }

    fun readStoredDtcs(): List<ObdDtc> {
        val resp = req(byteArrayOf(0x03))
        require(resp.isNotEmpty() && (resp[0].toInt() and 0xFF) == 0x43) {
            "Mode03 failed: ${resp.toHex()}"
        }
        val count = if (resp.size > 1) resp[1].toInt() and 0xFF else 0
        val data = resp.copyOfRange(2, resp.size)
        return (0 until count).mapNotNull { i ->
            val from = i * 2
            if (from + 2 > data.size) null
            else {
                val pair = data.copyOfRange(from, from + 2)
                ObdDtc(decodeObdDtc(pair), pair)
            }
        }
    }

    fun clearDtcs() {
        val resp = req(byteArrayOf(0x04))
        require(resp.isNotEmpty() && (resp[0].toInt() and 0xFF) == 0x44) {
            "Mode04 failed: ${resp.toHex()}"
        }
    }

    fun readVin(): String {
        val resp = req(byteArrayOf(0x09, 0x02))
        require(resp.isNotEmpty() && (resp[0].toInt() and 0xFF) == 0x49) {
            "Mode09 failed: ${resp.toHex()}"
        }
        val vinBytes = if (resp.size > 3) resp.copyOfRange(3, resp.size) else byteArrayOf()
        return vinBytes.toString(Charsets.US_ASCII).trim('\u0000', ' ')
    }

    fun readLiveBasics(): List<LiveParam> {
        val specs = listOf(
            Spec(0x0C, "Обороты двигателя", "об/мин") { r ->
                if (r.size < 2) 0.0 else (((r[0].toInt() and 0xFF) shl 8) or (r[1].toInt() and 0xFF)) / 4.0
            },
            Spec(0x0D, "Скорость", "км/ч") { r -> (r.getOrNull(0)?.toInt()?.and(0xFF) ?: 0).toDouble() },
            Spec(0x05, "Темп. ОЖ", "°C") { r -> ((r.getOrNull(0)?.toInt()?.and(0xFF) ?: 40) - 40).toDouble() },
            Spec(0x0B, "MAP", "кПа") { r -> (r.getOrNull(0)?.toInt()?.and(0xFF) ?: 0).toDouble() },
            Spec(0x11, "Дроссель", "%") { r ->
                ((r.getOrNull(0)?.toInt()?.and(0xFF) ?: 0) * 100.0) / 255.0
            },
            Spec(0x0F, "Темп. впуска", "°C") { r ->
                ((r.getOrNull(0)?.toInt()?.and(0xFF) ?: 40) - 40).toDouble()
            },
        )
        return specs.map { spec ->
            try {
                val raw = readPid(spec.pid)
                LiveParam(spec.pid, spec.name, round(spec.decode(raw) * 10) / 10.0, spec.unit, raw)
            } catch (e: Exception) {
                LiveParam(spec.pid, "${spec.name} (ошибка)", Double.NaN, spec.unit, e.message?.toByteArray() ?: byteArrayOf())
            }
        }
    }

    private data class Spec(
        val pid: Int,
        val name: String,
        val unit: String,
        val decode: (ByteArray) -> Double,
    )
}

internal fun ByteArray.toHex(): String =
    joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
