package ru.home.skoda.scanner.bridge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonLiteTest {
    @Test
    fun hexRoundTrip() {
        val raw = byteArrayOf(0x01, 0x0C, 0xFF.toByte())
        assertEquals("010cff", Hex.encode(raw))
        assertTrue(Hex.decode("010CFF").contentEquals(raw))
    }

    @Test
    fun parseFields() {
        val json = """{"id":4,"ok":true,"payloadHex":"410c","error":"nope"}"""
        assertEquals(4, JsonLite.intField(json, "id"))
        assertEquals(true, JsonLite.boolField(json, "ok"))
        assertEquals("410c", JsonLite.stringField(json, "payloadHex"))
        assertEquals("nope", JsonLite.stringField(json, "error"))
    }

    @Test
    fun objBuilder() {
        val s = JsonLite.obj("id" to 1, "ok" to false, "error" to "boom")
        assertTrue(s.contains("\"id\":1"))
        assertTrue(s.contains("\"ok\":false"))
        assertFalse(JsonLite.boolField(s, "ok")!!)
        assertEquals("boom", JsonLite.stringField(s, "error"))
    }
}
