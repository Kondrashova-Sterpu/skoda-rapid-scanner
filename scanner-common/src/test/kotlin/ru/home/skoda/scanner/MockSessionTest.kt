package ru.home.skoda.scanner

import ru.home.skoda.scanner.protocols.decodeObdDtc
import ru.home.skoda.scanner.protocols.decodeUdsDtc
import ru.home.skoda.scanner.session.DiagnosticSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MockSessionTest {
    @Test
    fun decodeObd() {
        assertEquals("P0301", decodeObdDtc(byteArrayOf(0x03, 0x01)))
        assertEquals("P0420", decodeObdDtc(byteArrayOf(0x04, 0x20)))
    }

    @Test
    fun decodeUds() {
        assertEquals("P030100", decodeUdsDtc(byteArrayOf(0x03, 0x01, 0x00)))
        assertEquals("P042000", decodeUdsDtc(byteArrayOf(0x04, 0x20, 0x00)))
    }

    @Test
    fun mockConnectVinDtcLive() {
        val s = DiagnosticSession()
        val info = s.connectMock()
        assertEquals("mock", info.mode)
        assertTrue(s.connected)

        assertTrue(s.readVin().startsWith("TMB"))
        assertTrue(s.readObdDtcs().any { it.code == "P0301" })
        assertTrue(s.readUdsDtcs().isNotEmpty())

        val live = s.readLive()
        assertTrue(live.any { it.name == "Обороты двигателя" })
        val rpm = live.first { it.name == "Обороты двигателя" }
        assertEquals(2000.0, rpm.value, 0.1)

        s.clearObdDtcs()
        assertTrue(s.readObdDtcs().isEmpty())

        s.connectMock()
        s.clearUdsDtcs()
        assertTrue(s.readUdsDtcs().isEmpty())
        s.disconnect()
    }

    @Test
    fun mockListEcus() {
        val s = DiagnosticSession()
        s.connectMock()
        val found = s.listEcus()
        assertTrue(found.any { it.name.startsWith("Двигатель") })
        s.disconnect()
    }
}
