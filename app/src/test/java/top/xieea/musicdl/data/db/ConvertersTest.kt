package top.xieea.musicdl.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `source lists round trip through the database representation`() {
        val sources = listOf("kuwo", "kugou", "netease")
        val stored = converters.fromStringList(sources)
        assertEquals("kuwo,kugou,netease", stored)
        assertEquals(sources, converters.toStringList(stored))
    }

    @Test
    fun `blank and null representations decode to an empty list`() {
        assertEquals(emptyList<String>(), converters.toStringList(null))
        assertEquals(emptyList<String>(), converters.toStringList(""))
        assertEquals(emptyList<String>(), converters.toStringList("  "))
    }

    @Test
    fun `unexpected separators and blanks are tolerated`() {
        assertEquals(listOf("kuwo", "qq"), converters.toStringList(" kuwo , , qq "))
        assertEquals("", converters.fromStringList(null))
        assertTrue(converters.fromStringList(emptyList()).isEmpty())
    }
}
