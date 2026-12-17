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
 * Env / properties:
 * - `SKODA_BRIDGE_JAVA` / `skoda.bridge.java` → 32-bit java.exe
 * - `SKODA_BRIDGE_JAR` / `skoda.bridge.jar` → scanner-bridge-*.jar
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
    private var lastExitCode: Int? = null

    val running: Boolean get() = process?.isAlive == true

    fun start() {
        if (running) return
        BridgeLog.append("starting: java=$javaPath jar=$jarPath")

        val java = File(javaPath)
        val jar = File(jarPath)
        if (!java.isFile) {
            error(
                "SKODA_BRIDGE_JAVA is missing or not a file:\n  $javaPath\n" +
                    "Install JDK 17 Windows x86 and set SKODA_BRIDGE_JAVA to …\\bin\\java.exe",
            )
        }
        if (!jar.isFile) {
            error(
                "Bridge JAR not found:\n  $jarPath\n" +
                    "Run:  .\\gradlew.bat :scanner-bridge:jar\n" +
                    "Or set SKODA_BRIDGE_JAR to the built scanner-bridge-1.0.0.jar",
            )
        }

        val preflight = BridgeLocator.probeJvmBitness(java.absolutePath)
        BridgeLog.append("preflight JVM bitness=$preflight for $javaPath")
        when (preflight) {
            "64" -> error(
                "SKODA_BRIDGE_JAVA points to a 64-bit java.exe:\n  $javaPath\n" +
                    "smj2534.dll needs a 32-bit JVM. Install Temurin/Adoptium JDK 17 x86 " +
                    "under Program Files (x86) and set SKODA_BRIDGE_JAVA to that java.exe.",
            )
            "32" -> { /* ok */ }
            else -> BridgeLog.append(
                "WARNING: could not confirm JVM bitness (got '$preflight'). " +
                    "Continuing; ping will re-check.",
            )
        }

        val pb = ProcessBuilder(
            java.absolutePath,
            "-Xmx256m",
            "-Dfile.encoding=UTF-8",
            "-jar",
            jar.absolutePath,
        ).redirectError(ProcessBuilder.Redirect.PIPE)

        val p = try {
            pb.start()
        } catch (e: Exception) {
            error("failed to start bridge process: ${e.message}\njava=$javaPath\njar=$jarPath")
        }

        Thread({
            try {
                p.errorStream.bufferedReader(StandardCharsets.UTF_8).use { br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        BridgeLog.append(line!!)
                    }
                }
            } catch (e: Exception) {
                BridgeLog.append("stderr reader ended: ${e.message}")
            }
        }, "scanner-bridge-stderr").apply { isDaemon = true; start() }

        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream, StandardCharsets.UTF_8))
        reader = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))

        // Give a crashed-on-startup jar a moment so we can report exit code + stderr.
        Thread.sleep(50)
        if (!p.isAlive) {
            lastExitCode = p.exitValue()
            error(deadBridgeMessage("exited immediately after start", lastExitCode))
        }

        val pong = try {
            call("ping", timeoutHint = "ping")
        } catch (e: Exception) {
            error(deadBridgeMessage("ping failed: ${e.message}", exitCodeOrNull()))
        }
        if (pong["ok"] != true) {
            error("bridge ping returned error: ${pong["error"] ?: pong}\n${BridgeLog.recent()}")
        }
        val bitness = pong["bitness"]?.toString()
        if (bitness == "64") {
            closeQuietly(destroy = true)
            error(
                "Bridge process reports 64-bit JVM (bitness=$bitness).\n" +
                    "SKODA_BRIDGE_JAVA must be 32-bit java.exe.\n  $javaPath",
            )
        }
        BridgeLog.append("ready (bitness=$bitness)")
    }

    fun open(dllPath: String) {
        ensureStarted()
        requireOk(call("open", "dll" to dllPath), "open")
    }

    fun connect(baud: Int = 500_000) {
        ensureStarted()
        requireOk(call("connect", "baud" to baud), "connect")
    }

    fun filter(tx: Int, rx: Int) {
        ensureStarted()
        requireOk(call("filter", "tx" to tx, "rx" to rx), "filter")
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
        requireOk(resp, "request")
        return hexToBytes(resp["payloadHex"]?.toString() ?: "")
    }

    fun bridgeClose() {
        if (!running) return
        try {
            // Soft close — ignore protocol errors; process will be destroyed next.
            call("close")
        } catch (e: Exception) {
            BridgeLog.append("close cmd: ${e.message}")
        }
    }

    override fun close() {
        closeQuietly(destroy = true)
    }

    private fun closeQuietly(destroy: Boolean) {
        try {
            if (destroy && running) bridgeClose()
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
            if (destroy) {
                p.destroy()
                p.waitFor(2, TimeUnit.SECONDS)
                if (p.isAlive) p.destroyForcibly()
            }
            if (!p.isAlive) {
                lastExitCode = runCatching { p.exitValue() }.getOrNull()
            }
        }
        process = null
        writer = null
        reader = null
    }

    private fun ensureStarted() {
        if (!running) start()
    }

    private fun call(
        cmd: String,
        vararg fields: Pair<String, Any>,
        timeoutHint: String = cmd,
    ): Map<String, Any?> {
        synchronized(lock) {
            val p = process
            if (p == null || !p.isAlive) {
                error(deadBridgeMessage("not running before $timeoutHint", lastExitCode ?: exitCodeOrNull()))
            }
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
            BridgeLog.append("→ $cmd id=$id")
            val w = writer ?: error("bridge writer missing")
            val r = reader ?: error("bridge reader missing")
            try {
                w.write(req)
                w.newLine()
                w.flush()
            } catch (e: Exception) {
                error(deadBridgeMessage("write failed on $cmd: ${e.message}", exitCodeOrNull()))
            }

            val line = try {
                r.readLine()
            } catch (e: Exception) {
                error(deadBridgeMessage("read failed on $cmd: ${e.message}", exitCodeOrNull()))
            }
            if (line == null) {
                error(deadBridgeMessage("closed unexpectedly during $cmd", exitCodeOrNull()))
            }
            // Skip blank / non-JSON noise on stdout without killing the session.
            val jsonLine = line!!.trim().let { first ->
                if (first.startsWith("{")) first
                else {
                    BridgeLog.append("skipping non-JSON stdout: $first")
                    var next: String? = null
                    repeat(5) {
                        next = try {
                            r.readLine()
                        } catch (_: Exception) {
                            null
                        }
                        if (next == null) {
                            error(deadBridgeMessage("no JSON after noise during $cmd", exitCodeOrNull()))
                        }
                        if (next!!.trim().startsWith("{")) return@let next!!.trim()
                        BridgeLog.append("skipping non-JSON stdout: ${next!!.trim()}")
                    }
                    error("bridge sent no JSON response for $cmd. Recent log:\n${BridgeLog.recent()}")
                }
            }
            val parsed = parseObject(jsonLine)
            if (parsed["ok"] == false) {
                BridgeLog.append("← $cmd error: ${parsed["error"]}")
            } else {
                BridgeLog.append("← $cmd ok")
            }
            return parsed
        }
    }

    /**
     * Command-level failures stay as exceptions to the caller but do **not**
     * tear down the bridge process (unless it already died).
     */
    private fun requireOk(resp: Map<String, Any?>, cmd: String) {
        if (resp["ok"] != true) {
            val err = resp["error"]?.toString() ?: "bridge error: $resp"
            error("$cmd failed: $err\n${BridgeLog.recent(20)}")
        }
    }

    private fun exitCodeOrNull(): Int? {
        val p = process ?: return lastExitCode
        return if (!p.isAlive) runCatching { p.exitValue() }.getOrNull() else null
    }

    private fun deadBridgeMessage(why: String, exit: Int?): String = buildString {
        append("bridge $why")
        if (exit != null) append(" (exit=$exit)")
        append('\n')
        append("java=$javaPath\n")
        append("jar=$jarPath\n")
        val log = BridgeLog.recent(50)
        if (log.isNotBlank()) {
            append("── bridge log ──\n")
            append(log)
        } else {
            append("(no bridge stderr captured yet)")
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
        candidates.sortedByDescending { it.contains("17") }.firstOrNull()?.let { return it }
        return File(pf86, """Eclipse Adoptium\jdk-17.0.13+11-hotspot\bin\java.exe""").absolutePath
    }

    fun findBridgeJar(): String {
        System.getProperty("skoda.bridge.jar")?.takeIf { it.isNotBlank() }?.let { return it }
        System.getenv("SKODA_BRIDGE_JAR")?.takeIf { it.isNotBlank() }?.let { return it }

        val names = listOf("scanner-bridge-1.0.0.jar", "scanner-bridge.jar")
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
            dir.listFiles { f ->
                f.isFile && f.name.startsWith("scanner-bridge") && f.name.endsWith(".jar")
            }?.firstOrNull()?.let { return it.absolutePath }
        }
        return File("scanner-bridge/build/libs/scanner-bridge-1.0.0.jar").absolutePath
    }

    /** Returns "32", "64", or "?" by probing `java -XshowSettings:property -version`. */
    fun probeJvmBitness(javaExe: String): String {
        return try {
            val p = ProcessBuilder(javaExe, "-XshowSettings:property", "-version")
                .redirectErrorStream(true)
                .start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(5, TimeUnit.SECONDS)
            val m = Regex("""sun\.arch\.data\.model\s*=\s*(\d+)""").find(out)
            m?.groupValues?.get(1) ?: when {
                out.contains("32-Bit", ignoreCase = true) -> "32"
                out.contains("64-Bit", ignoreCase = true) -> "64"
                else -> "?"
            }
        } catch (_: Exception) {
            "?"
        }
    }
}
