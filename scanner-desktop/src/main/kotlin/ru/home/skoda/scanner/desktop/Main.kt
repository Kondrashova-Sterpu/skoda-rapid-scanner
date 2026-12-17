package ru.home.skoda.scanner.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.home.skoda.scanner.bridge.BridgeLog
import ru.home.skoda.scanner.j2534.J2534Transport
import ru.home.skoda.scanner.j2534.WindowsJ2534Discovery
import ru.home.skoda.scanner.session.DiagnosticSession

fun main() = application {
    val session = remember {
        DiagnosticSession(
            j2534Factory = J2534Transport.Factory,
            discovery = WindowsJ2534Discovery,
        )
    }
    Window(
        onCloseRequest = {
            session.disconnect()
            exitApplication()
        },
        title = "Skoda Rapid Scanner — Scanmatik J2534 MVP",
        state = rememberWindowState(width = 900.dp, height = 640.dp),
    ) {
        MaterialTheme {
            ScannerApp(session)
        }
    }
}

@Composable
private fun ScannerApp(session: DiagnosticSession) {
    var status by remember { mutableStateOf("Disconnected — use Mock without hardware") }
    var log by remember { mutableStateOf("Scope: read/clear DTC + live OBD. No coding/flashing.\n") }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    fun append(line: String) {
        log += line + "\n"
    }

    DisposableEffect(Unit) {
        val listener: (String) -> Unit = { line ->
            // Bridge stderr arrives off the UI thread.
            scope.launch { append(line) }
        }
        BridgeLog.addListener(listener)
        onDispose { BridgeLog.removeListener(listener) }
    }

    fun runBg(title: String, block: () -> String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { block() }.fold(
                    onSuccess = { "[$title] $it" },
                    onFailure = { ex ->
                        "[$title] ERROR: ${ex.message ?: ex::class.simpleName}"
                    },
                )
            }
            append(result)
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = {
                runCatching {
                    val info = session.connectMock()
                    status = "Connected: ${info.deviceName} (${info.mode})"
                    append("Mock transport ready.")
                }.onFailure { append("Mock ERROR: ${it.message}") }
            }) { Text("Mock connect") }

            Button(onClick = {
                runBg("J2534") {
                    val info = session.connectJ2534()
                    status = "Connected: ${info.deviceName}"
                    "${info.deviceName} @ ${info.dllPath}"
                }
            }) { Text("J2534 connect") }

            Button(onClick = {
                session.disconnect()
                status = "Disconnected"
                append("Disconnected.")
            }) { Text("Disconnect") }

            Button(onClick = {
                val devices = session.listDevices()
                if (devices.isEmpty()) append("No J2534 devices.")
                else devices.forEach {
                    val mark = if (it.isScanmatik) " [Scanmatik]" else ""
                    append("Device:$mark ${it.vendor} / ${it.name} -> ${it.functionLibrary}")
                }
            }) { Text("List devices") }
        }

        Text(status, style = MaterialTheme.typography.subtitle1)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("ECUs") {
                    session.listEcus().joinToString("; ") {
                        "${it.name} tx=0x${it.txId.toString(16)} rx=0x${it.rxId.toString(16)}"
                    }.ifBlank { "no ECUs answered probe" }
                }
            }) { Text("List ECUs") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("VIN") { session.readVin() }
            }) { Text("Read VIN") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("OBD DTC") {
                    session.readObdDtcs().joinToString(", ") { it.code }.ifBlank { "(none)" }
                }
            }) { Text("Read OBD DTCs") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("Clear OBD") {
                    session.clearObdDtcs()
                    "ok"
                }
            }) { Text("Clear OBD DTCs") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("UDS DTC") {
                    session.readUdsDtcs().joinToString(", ") {
                        "${it.code}(st=${it.status.toString(16).padStart(2, '0')})"
                    }.ifBlank { "(none)" }
                }
            }) { Text("Read UDS DTCs") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("Clear UDS") {
                    session.clearUdsDtcs()
                    "ok"
                }
            }) { Text("Clear UDS DTCs") }

            Button(onClick = {
                if (!session.connected) append("Not connected")
                else runBg("Live") {
                    session.readLive().joinToString(" | ") { "${it.name}=${it.value}${it.unit}" }
                }
            }) { Text("Live params") }
        }

        Text(
            log,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
                .padding(8.dp),
        )

        Text(
            "Windows: JDK 21 x64 app + 32-bit scanner-bridge (SKODA_BRIDGE_JAVA → x86 java.exe). " +
                "Install Scanmatik J2534 from scanmatik.ru. Mock works without hardware/bridge.",
            style = MaterialTheme.typography.caption,
        )
    }
}
