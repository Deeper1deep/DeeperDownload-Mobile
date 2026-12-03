package com.deeper.download.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniJsonTest {

    @Test
    fun objectsArraysAndScalars() {
        val root = MiniJson.parseObject(
            """{"name":"Deeper","code":42,"ratio":1.5,"ok":true,"missing":null,"tags":["a","b"],"nested":{"x":1}}""",
        )!!
        assertEquals("Deeper", root.jstr("name"))
        assertEquals(42L, root.jlong("code"))
        assertEquals(1.5, root.jnum("ratio")!!, 0.0)
        assertEquals(true, root["ok"])
        assertTrue(root.containsKey("missing"))
        assertNull(root["missing"])
        assertEquals(listOf("a", "b"), root.jarr("tags"))
        assertEquals(1L, root.jobj("nested")!!.jlong("x"))
    }

    @Test
    fun escapesAndUnicode() {
        val root = MiniJson.parseObject("""{"s":"line\nbreak \"quoted\" A café"}""")!!
        assertEquals("line\nbreak \"quoted\" A café", root.jstr("s"))
    }

    @Test
    fun wholeAndFractionNumbers() {
        val root = MiniJson.parseObject("""{"a":7,"b":-3,"c":2.5e2,"d":0.25}""")!!
        assertTrue(root["a"] is Long)
        assertEquals(-3L, root.jlong("b"))
        assertEquals(250.0, root.jnum("c")!!, 0.0)
        assertEquals(0.25, root.jnum("d")!!, 0.0)
    }

    @Test
    fun malformedInputThrowsAndParseObjectReturnsNull() {
        assertThrows(MiniJsonException::class.java) { MiniJson.parse("""{"a":}""") }
        assertThrows(MiniJsonException::class.java) { MiniJson.parse("""{"a":1} trailing""") }
        assertThrows(MiniJsonException::class.java) { MiniJson.parse("""[1,2""") }
        assertNull(MiniJson.parseObject("[1,2,3]"))
        assertNull(MiniJson.parseObject("not json"))
    }
}
