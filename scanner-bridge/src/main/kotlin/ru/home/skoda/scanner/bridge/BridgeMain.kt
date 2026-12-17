package ru.home.skoda.scanner.bridge

import ru.home.skoda.scanner.j2534.PassThru
import ru.home.skoda.scanner.j2534.PassThruError
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * 32-bit J2534 helper process.
 *
 * Speak newline-delimited JSON on stdin/stdout. Must be launched with a **32-bit**
 * JRE so `smj2534.dll` can load. The 64-bit Compose app is the client.
 *
 * Protocol (one object per line):
 * ```
 * {"id":1,"cmd":"open","dll":"C:\\\\...\\\\smj2534.dll"}
 * {"id":2,"cmd":"connect","baud":500000}
 * {"id":3,"cmd":"filter","tx":2016,"rx":2024}
 * {"id":4,"cmd":"request","tx":2016,"rx":2024,"timeoutMs":1000,"payloadHex":"010c"}
 * {"id":5,"cmd":"close"}
 * {"id":6,"cmd":"ping"}
 * ```
 * Responses: `{"id":N,"ok":true,...}` or `{"id":N,"ok":false,"error":"..."}`.
 */
fun main() {
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
        System.err.println("uncaught in ${t.name}: ${e.javaClass.name}: ${e.message}")
        e.printStackTrace(System.err)
    }

    val bitness = System.getProperty("sun.arch.data.model") ?: "?"
    System.err.println("scanner-bridge starting (JVM ${bitness}-bit)")
    if (bitness == "64") {
        System.err.println(
            "WARNING: this JVM is 64-bit; loading smj2534.dll will fail. " +
                "Use a 32-bit JDK 17 java.exe to launch this JAR.",
        )
    }

    val session = BridgeSession()
    val reader = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))
    while (true) {
        val line = try {
            reader.readLine()
        } catch (e: Throwable) {
            System.err.println("stdin read failed: ${e.message}")
            break
        } ?: break
        if (line.isBlank()) continue
        // Catch Throwable — UnsatisfiedLinkError (DLL bitness) is an Error, not Exception.
        val response = try {
            handleLine(session, line)
        } catch (e: Throwable) {
            System.err.println("cmd error: ${e.javaClass.simpleName}: ${e.message}")
            e.printStackTrace(System.err)
            val id = JsonLite.intField(line, "id") ?: 0
            JsonLite.obj(
                "id" to id,
                "ok" to false,
                "error" to "${e.javaClass.simpleName}: ${e.message ?: "error"}",
            )
        }
        try {
            println(response)
            System.out.flush()
        } catch (e: Throwable) {
            System.err.println("stdout write failed: ${e.message}")
            break
        }
    }
    System.err.println("scanner-bridge stdin closed; exiting")
    session.closeQuietly()
}

private fun handleLine(session: BridgeSession, line: String): String {
    val id = JsonLite.intField(line, "id") ?: 0
    val cmd = JsonLite.stringField(line, "cmd")
        ?: return JsonLite.obj("id" to id, "ok" to false, "error" to "missing cmd")

    return when (cmd) {
        "ping" -> JsonLite.obj(
            "id" to id,
            "ok" to true,
            "bitness" to (System.getProperty("sun.arch.data.model") ?: "?"),
        )
        "open" -> {
            val dll = JsonLite.stringField(line, "dll")
                ?: return JsonLite.obj("id" to id, "ok" to false, "error" to "missing dll")
            session.open(dll)
            JsonLite.obj("id" to id, "ok" to true)
        }
        "connect" -> {
            val baud = JsonLite.intField(line, "baud") ?: 500_000
            session.connect(baud)
            JsonLite.obj("id" to id, "ok" to true)
        }
        "filter" -> {
            val tx = JsonLite.intField(line, "tx") ?: 0x7E0
            val rx = JsonLite.intField(line, "rx") ?: 0x7E8
            session.filter(tx, rx)
            JsonLite.obj("id" to id, "ok" to true)
        }
        "request" -> {
            val tx = JsonLite.intField(line, "tx") ?: 0x7E0
            val rx = JsonLite.intField(line, "rx") ?: 0x7E8
            val timeoutMs = JsonLite.intField(line, "timeoutMs") ?: 1000
            val payloadHex = JsonLite.stringField(line, "payloadHex") ?: ""
            val payload = Hex.decode(payloadHex)
            val resp = session.request(payload, tx, rx, timeoutMs)
            JsonLite.obj(
                "id" to id,
                "ok" to true,
                "payloadHex" to Hex.encode(resp),
            )
        }
        "close" -> {
            session.closeQuietly()
            JsonLite.obj("id" to id, "ok" to true)
        }
        else -> JsonLite.obj("id" to id, "ok" to false, "error" to "unknown cmd: $cmd")
    }
}

/** Holds PassThru state for one bridge process (single client). */
class BridgeSession {
    private var pt: PassThru? = null
    private var txId = 0x7E0
    private var rxId = 0x7E8

    fun open(dllPath: String) {
        closeQuietly()
        val p = PassThru(dllPath)
        p.open()
        pt = p
    }

    fun connect(baudrate: Int) {
        val p = pt ?: error("open first")
        p.connect(baudrate = baudrate)
        p.startIso15765FlowFilter(0x7E0, 0x7E8)
        txId = 0x7E0
        rxId = 0x7E8
    }

    fun filter(tx: Int, rx: Int) {
        val p = pt ?: error("open first")
        p.stopFilter()
        p.startIso15765FlowFilter(tx, rx)
        txId = tx
        rxId = rx
    }

    fun request(payload: ByteArray, tx: Int, rx: Int, timeoutMs: Int): ByteArray {
        val p = pt ?: error("not connected")
        if (tx != txId || rx != rxId) {
            filter(tx, rx)
        }
        p.write(payload, canId = tx, timeoutMs = timeoutMs)
        val reads = maxOf(1, timeoutMs / 50)
        repeat(reads) {
            for (data in p.read(timeoutMs = minOf(50, timeoutMs))) {
                if (data.size < 5) continue
                val msgId = ((data[0].toInt() and 0xFF) shl 24) or
                    ((data[1].toInt() and 0xFF) shl 16) or
                    ((data[2].toInt() and 0xFF) shl 8) or
                    (data[3].toInt() and 0xFF)
                if (msgId == rx) return data.copyOfRange(4, data.size)
            }
        }
        error("no response from 0x${rx.toString(16)} within ${timeoutMs} ms")
    }

    fun closeQuietly() {
        try {
            pt?.close()
        } catch (_: PassThruError) {
        } catch (_: Exception) {
        }
        pt = null
    }
}

object Hex {
    fun encode(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    fun decode(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "")
        if (clean.isEmpty()) return byteArrayOf()
        require(clean.length % 2 == 0) { "odd hex length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}

/** Tiny JSON field extractor / builder (no external deps). */
object JsonLite {
    fun stringField(json: String, key: String): String? {
        val re = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val m = re.find(json) ?: return null
        return unescape(m.groupValues[1])
    }

    fun intField(json: String, key: String): Int? {
        val re = Regex(""""$key"\s*:\s*(-?\d+)""")
        return re.find(json)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun boolField(json: String, key: String): Boolean? {
        val re = Regex(""""$key"\s*:\s*(true|false)""")
        return re.find(json)?.groupValues?.get(1)?.toBooleanStrictOrNull()
    }

    fun obj(vararg pairs: Pair<String, Any?>): String = buildString {
        append('{')
        pairs.forEachIndexed { i, (k, v) ->
            if (i > 0) append(',')
            append('"').append(k).append('"').append(':')
            when (v) {
                null -> append("null")
                is Boolean, is Number -> append(v.toString())
                else -> append('"').append(escape(v.toString())).append('"')
            }
        }
        append('}')
    }

    private fun escape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
