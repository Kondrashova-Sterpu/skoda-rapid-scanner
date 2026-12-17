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
        title = "Сканер Skoda Rapid — Scanmatik J2534 (MVP)",
        state = rememberWindowState(width = 900.dp, height = 640.dp),
    ) {
        MaterialTheme {
            ScannerApp(session)
        }
    }
}

@Composable
private fun ScannerApp(session: DiagnosticSession) {
    var status by remember {
        mutableStateOf("Нет соединения — для проверки без адаптера используйте Mock")
    }
    var log by remember {
        mutableStateOf(
            "Назначение: чтение/очистка DTC и живые параметры OBD. Кодирование и прошивка не поддерживаются.\n",
        )
    }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    fun append(line: String) {
        log += line + "\n"
    }

    DisposableEffect(Unit) {
        val listener: (String) -> Unit = { line ->
            // Сообщения bridge приходят не из UI-потока.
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
                        "[$title] ОШИБКА: ${ex.message ?: ex::class.simpleName}"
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
                    status = "Подключено: ${info.deviceName} (${info.mode})"
                    append("Mock-транспорт готов.")
                }.onFailure { append("Mock ОШИБКА: ${it.message}") }
            }) { Text("Mock-подключение") }

            Button(onClick = {
                runBg("J2534") {
                    val info = session.connectJ2534()
                    status = "Подключено: ${info.deviceName}"
                    "${info.deviceName} @ ${info.dllPath}"
                }
            }) { Text("Подключить J2534") }

            Button(onClick = {
                session.disconnect()
                status = "Нет соединения"
                append("Отключено.")
            }) { Text("Отключить") }

            Button(onClick = {
                val devices = session.listDevices()
                if (devices.isEmpty()) append("Устройства J2534 не найдены.")
                else devices.forEach {
                    val mark = if (it.isScanmatik) " [Scanmatik]" else ""
                    append("Устройство:$mark ${it.vendor} / ${it.name} -> ${it.functionLibrary}")
                }
            }) { Text("Список устройств") }
        }

        Text(status, style = MaterialTheme.typography.subtitle1)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("ЭБУ") {
                    session.listEcus().joinToString("; ") {
                        "${it.name} tx=0x${it.txId.toString(16)} rx=0x${it.rxId.toString(16)}"
                    }.ifBlank { "ни один ЭБУ не ответил на опрос" }
                }
            }) { Text("Список ЭБУ") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("VIN") { session.readVin() }
            }) { Text("Читать VIN") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("OBD DTC") {
                    session.readObdDtcs().joinToString(", ") { it.code }.ifBlank { "(нет)" }
                }
            }) { Text("Читать OBD DTC") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("Очистка OBD") {
                    session.clearObdDtcs()
                    "готово"
                }
            }) { Text("Очистить OBD DTC") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("UDS DTC") {
                    session.readUdsDtcs().joinToString(", ") {
                        "${it.code}(st=${it.status.toString(16).padStart(2, '0')})"
                    }.ifBlank { "(нет)" }
                }
            }) { Text("Читать UDS DTC") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("Очистка UDS") {
                    session.clearUdsDtcs()
                    "готово"
                }
            }) { Text("Очистить UDS DTC") }

            Button(onClick = {
                if (!session.connected) append("Сначала подключитесь")
                else runBg("Живые") {
                    session.readLive().joinToString(" | ") { "${it.name}=${it.value}${it.unit}" }
                }
            }) { Text("Живые параметры") }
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
            "Windows: приложение на JDK 21 x64 + 32-битный scanner-bridge " +
                "(SKODA_BRIDGE_JAVA → x86 java.exe). Драйвер Scanmatik J2534 — с scanmatik.ru. " +
                "Mock работает без адаптера и без bridge.",
            style = MaterialTheme.typography.caption,
        )
    }
}
