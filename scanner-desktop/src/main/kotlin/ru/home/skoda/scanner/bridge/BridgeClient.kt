package ru.home.skoda.scanner.bridge

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Spawns the 32-bit `scanner-bridge` process and speaks NDJSON over stdin/stdout.
 *
 * Resolution order for Java:
 * 1. system property `skoda.bridge.java`
 * 2. env `SKODA_BRIDGE_JAVA`
 * 3. common 32-bit JDK paths under Program Files (x86)
 *
 * Resolution order for bridge JAR:
 * 1. `skoda.bridge.jar` / `SKODA_BRIDGE_JAR`
 * 2. `scanner-bridge/build/libs/scanner-bridge-1.0.0.jar` relative to CWD / repo root
 * 3. `bridge/scanner-bridge.jar` next to the app
 */
class BridgeClient(
    private val javaPath: String = BridgeLocator.findJava32(),
    private val jarPath: String = BridgeLocator.findBridgeJar(),
) : AutoCloseable {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private val nextId = AtomicInteger(1)
    private val lock = Any()

    val running: Boolean get() = process?.isAlive == true

    fun start() {
        if (running) return
        val java = File(javaPath)
        val jar = File(jarPath)
        require(java.isFile) {
            "32-bit java not found at $javaPath. Set SKODA_BRIDGE_JAVA to …\\bin\\java.exe (x86 JDK 17)."
        }
        require(jar.isFile) {
            "Bridge JAR not found at $jarPath. Build with: gradlew :scanner-bridge:jar " +
                "or set SKODA_BRIDGE_JAR."
        }
        val pb = ProcessBuilder(java.absolutePath, "-jar", jar.absolutePath)
            .redirectError(ProcessBuilder.Redirect.PIPE)
        val p = pb.start()
        // Drain stderr so the pipe never blocks.
        Thread({
            p.errorStream.bufferedReader().useLines { lines ->
                lines.forEach { System.err.println("[bridge] $it") }
            }
        }, "scanner-bridge-stderr").apply { isDaemon = true; start() }

        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream, StandardCharsets.UTF_8))
        reader = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))

        val pong = call("ping")
        if (pong["ok"] != true) {
            close()
            error("bridge ping failed: $pong")
        }
        val bitness = pong["bitness"]?.toString()
        if (bitness == "64") {
            close()
            error(
                "bridge JVM is 64-bit (bitness=$bitness). " +
                    "Point SKODA_BRIDGE_JAVA at a 32-bit java.exe (JDK 17 x86).",
            )
        }
    }

    fun open(dllPath: String) {
        ensureStarted()
        requireOk(call("open", "dll" to dllPath))
    }

    fun connect(baud: Int = 500_000) {
        ensureStarted()
        requireOk(call("connect", "baud" to baud))
    }

    fun filter(tx: Int, rx: Int) {
        ensureStarted()
        requireOk(call("filter", "tx" to tx, "rx" to rx))
    }

    fun request(
        payload: ByteArray,
        tx: Int,
        rx: Int,
        timeoutMs: Int,
    ): ByteArray {
        ensureStarted()
        val resp = call(
            "request",
            "tx" to tx,
            "rx" to rx,
            "timeoutMs" to timeoutMs,
            "payloadHex" to payload.toHex(),
        )
        requireOk(resp)
        return hexToBytes(resp["payloadHex"]?.toString() ?: "")
    }

    fun bridgeClose() {
        if (!running) return
        try {
            requireOk(call("close"))
        } catch (_: Exception) {
        }
    }

    override fun close() {
        try {
            bridgeClose()
        } catch (_: Exception) {
        }
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        try {
            reader?.close()
        } catch (_: Exception) {
        }
        process?.let { p ->
            p.destroy()
            p.waitFor(2, TimeUnit.SECONDS)
            if (p.isAlive) p.destroyForcibly()
        }
        process = null
        writer = null
        reader = null
    }

    private fun ensureStarted() {
        if (!running) start()
    }

    private fun call(cmd: String, vararg fields: Pair<String, Any>): Map<String, Any?> {
        synchronized(lock) {
            val id = nextId.getAndIncrement()
            val req = buildString {
                append('{')
                append("\"id\":").append(id).append(',')
                append("\"cmd\":\"").append(cmd).append('"')
                for ((k, v) in fields) {
                    append(',')
                    append('"').append(k).append('"').append(':')
                    when (v) {
                        is Number, is Boolean -> append(v)
                        else -> append('"').append(escape(v.toString())).append('"')
                    }
                }
                append('}')
            }
            val w = writer ?: error("bridge not started")
            val r = reader ?: error("bridge not started")
            w.write(req)
            w.newLine()
            w.flush()
            val line = r.readLine() ?: error("bridge closed unexpectedly")
            return parseObject(line)
        }
    }

    private fun requireOk(resp: Map<String, Any?>) {
        if (resp["ok"] != true) {
            error(resp["error"]?.toString() ?: "bridge error: $resp")
        }
    }

    companion object {
        private fun escape(s: String): String = buildString {
            for (c in s) {
                when (c) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    else -> append(c)
                }
            }
        }

        private fun parseObject(json: String): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            Regex(""""(\w+)"\s*:\s*(true|false|null|-?\d+|"(?:\\.|[^"\\])*")""")
                .findAll(json)
                .forEach { m ->
                    val key = m.groupValues[1]
                    val raw = m.groupValues[2]
                    out[key] = when {
                        raw == "true" -> true
                        raw == "false" -> false
                        raw == "null" -> null
                        raw.startsWith("\"") -> raw.substring(1, raw.length - 1)
                            .replace("\\\"", "\"")
                            .replace("\\\\", "\\")
                        else -> raw.toLongOrNull() ?: raw
                    }
                }
            return out
        }

        private fun ByteArray.toHex(): String =
            joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

        private fun hexToBytes(hex: String): ByteArray {
            val clean = hex.trim()
            if (clean.isEmpty()) return byteArrayOf()
            return ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
    }
}

object BridgeLocator {
    fun findJava32(): String {
        System.getProperty("skoda.bridge.java")?.takeIf { it.isNotBlank() }?.let { return it }
        System.getenv("SKODA_BRIDGE_JAVA")?.takeIf { it.isNotBlank() }?.let { return it }

        val candidates = mutableListOf<String>()
        val pf86 = System.getenv("ProgramFiles(x86)") ?: """C:\Program Files (x86)"""
        val roots = listOf(
            File(pf86, "Eclipse Adoptium"),
            File(pf86, "Java"),
            File(pf86, "Microsoft"),
            File(pf86, "Semeru"),
            File(pf86, "Zulu"),
            File(pf86, "Temurin"),
        )
        for (root in roots) {
            if (!root.isDirectory) continue
            root.walkTopDown().maxDepth(4).forEach { f ->
                if (f.name.equals("java.exe", ignoreCase = true) && f.isFile) {
                    candidates += f.absolutePath
                }
            }
        }
        // Prefer jdk-17 paths
        candidates.sortedByDescending { it.contains("17") }.firstOrNull()?.let { return it }
        return File(pf86, """Eclipse Adoptium\jdk-17.0.13+11-hotspot\bin\java.exe""").absolutePath
    }

    fun findBridgeJar(): String {
        System.getProperty("skoda.bridge.jar")?.takeIf { it.isNotBlank() }?.let { return it }
        System.getenv("SKODA_BRIDGE_JAR")?.takeIf { it.isNotBlank() }?.let { return it }

        val names = listOf(
            "scanner-bridge-1.0.0.jar",
            "scanner-bridge.jar",
        )
        val dirs = listOf(
            File("scanner-bridge/build/libs"),
            File("../scanner-bridge/build/libs"),
            File("bridge"),
            File("."),
            File(System.getProperty("user.dir") ?: "."),
        )
        for (dir in dirs) {
            for (name in names) {
                val f = File(dir, name)
                if (f.isFile) return f.absolutePath
            }
            // any scanner-bridge*.jar
            dir.listFiles { f -> f.isFile && f.name.startsWith("scanner-bridge") && f.name.endsWith(".jar") }
                ?.firstOrNull()
                ?.let { return it.absolutePath }
        }
        return File("scanner-bridge/build/libs/scanner-bridge-1.0.0.jar").absolutePath
    }
}
