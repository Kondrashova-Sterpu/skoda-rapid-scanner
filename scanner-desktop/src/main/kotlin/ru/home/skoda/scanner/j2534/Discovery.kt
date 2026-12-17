package ru.home.skoda.scanner.j2534

import ru.home.skoda.scanner.session.J2534DeviceDiscovery
import ru.home.skoda.scanner.session.J2534DeviceInfo
import java.io.File

/** Discover registered J2534 PassThru libraries (Windows registry via `reg query`). */
object WindowsJ2534Discovery : J2534DeviceDiscovery {
    private const val DEFAULT_SCANMATIK_DLL =
        """C:\Program Files (x86)\Scanmatik\smj2534.dll"""

    private val registryRoots = listOf(
        """HKLM\SOFTWARE\WOW6432Node\PassThruSupport.04.04""",
        """HKLM\SOFTWARE\PassThruSupport.04.04""",
    )

    override fun discover(): List<J2534DeviceInfo> {
        if (!System.getProperty("os.name").lowercase().contains("windows")) {
            return fallback()
        }
        val found = LinkedHashMap<String, J2534DeviceInfo>()
        for (root in registryRoots) {
            try {
                val keys = runCapture("reg", "query", root)
                val subKeys = keys.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith(root, ignoreCase = true) && it.length > root.length }
                    .toList()
                for (sub in subKeys) {
                    val values = runCapture("reg", "query", sub)
                    val name = regValue(values, "Name") ?: File(sub).name
                    val vendor = regValue(values, "Vendor") ?: ""
                    val dll = regValue(values, "FunctionLibrary") ?: continue
                    val key = dll.lowercase()
                    if (key !in found) {
                        found[key] = J2534DeviceInfo(
                            name = name,
                            vendor = vendor,
                            functionLibrary = dll,
                            isScanmatik = isScanmatik(name, vendor, dll),
                        )
                    }
                }
            } catch (_: Exception) {
                // ignore missing keys
            }
        }
        return found.values.toList().ifEmpty { fallback() }
    }

    private fun fallback(): List<J2534DeviceInfo> {
        val dll = DEFAULT_SCANMATIK_DLL
        val exists = File(dll).exists()
        return listOf(
            J2534DeviceInfo(
                name = if (exists) "Scanmatik - SM2 USB" else "Scanmatik - SM2 USB (expected)",
                vendor = "Scanmatik",
                functionLibrary = dll,
                isScanmatik = true,
            ),
        )
    }

    private fun isScanmatik(name: String, vendor: String, dll: String): Boolean {
        val blob = "$name $vendor $dll".lowercase()
        return "scanmatik" in blob || "smj2534" in blob || "sm2" in blob
    }

    private fun regValue(output: String, valueName: String): String? {
        val re = Regex("""^\s*$valueName\s+REG_\w+\s+(.+)$""", RegexOption.IGNORE_CASE)
        return output.lineSequence().mapNotNull { line ->
            re.matchEntire(line.trim())?.groupValues?.get(1)?.trim()
        }.firstOrNull()
    }

    private fun runCapture(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd)
            .redirectErrorStream(true)
            .start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return out
    }
}
