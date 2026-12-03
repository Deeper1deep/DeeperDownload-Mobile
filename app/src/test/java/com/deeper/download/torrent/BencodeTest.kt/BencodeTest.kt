package com.deeper.download.torrent
 
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
 
class BencodeTest {
    private fun dec(s: String) = Bencode.decode(s.toByteArray(Charsets.ISO_8859_1))
 
    private fun assertBad(s: String) {
        try {
            dec(s)
            fail("expected a BencodeException for: $s")
        } catch (expected: BencodeException) {
            // fine
        }
    }
 
    @Test
    fun decodesIntegers() {
        assertEquals(42L, (dec("i42e") as BInt).value)
        assertEquals(0L, (dec("i0e") as BInt).value)
        assertEquals(-7L, (dec("i-7e") as BInt).value)
    }
 
    @Test
    fun decodesByteStrings() {
        assertEquals("spam", (dec("4:spam") as BBytes).text())
        assertEquals("", (dec("0:") as BBytes).text())
        assertArrayEquals(byteArrayOf(0, -1, 65), (dec("3:\u0000\u00FFA") as BBytes).bytes)
    }
 
    @Test
    fun decodesListsAndDictionaries() {
        val list = dec("l4:spami3ee") as BList
        assertEquals(2, list.items.size)
        assertEquals("spam", (list.items[0] as BBytes).text())
        assertEquals(3L, (list.items[1] as BInt).value)
 
        val dict = dec("d3:cow3:moo4:spam4:eggse") as BDict
        assertEquals("moo", (dict.entries["cow"] as BBytes).text())
        assertEquals("eggs", (dict.entries["spam"] as BBytes).text())
    }
 
    @Test
    fun dictionaryRemembersWhereEachValueSat() {
        val source = "d1:ai1e1:bl1:xee"
        val dict = dec(source) as BDict
        val span = dict.spans.getValue("b")
        assertEquals("l1:xe", source.substring(span.start, span.end))
    }
 
    @Test
    fun acceptsEmptyContainers() {
        assertTrue((dec("le") as BList).items.isEmpty())
        assertTrue((dec("de") as BDict).entries.isEmpty())
    }
 
    @Test
    fun rejectsBrokenIntegers() {
        assertBad("i")
        assertBad("ie")
        assertBad("i-e")
        assertBad("i03e")
        assertBad("i-0e")
        assertBad("i12")
        assertBad("i1x2e")
        assertBad("i1234567890123456789e")
    }
 
    @Test
    fun rejectsBrokenStrings() {
        assertBad("4:spa")
        assertBad("4spam")
        assertBad("04:spam")
        assertBad("99999999999:x")
        assertBad("5")
    }
 
    @Test
    fun rejectsBrokenContainers() {
        assertBad("l")
        assertBad("li1e")
        assertBad("d")
        assertBad("d1:a")
        assertBad("di1ei2ee")
    }
 
    @Test
    fun rejectsEmptyAndUnknownAndTrailingData() {
        assertBad("")
        assertBad("x")
        assertBad("i1ei2e")
        assertBad("4:spamx")
    }
 
    @Test
    fun rejectsExcessiveNesting() {
        assertBad("l".repeat(100) + "e".repeat(100))
        // Just inside the limit still decodes.
        dec("l".repeat(60) + "e".repeat(60))
    }
}
 
