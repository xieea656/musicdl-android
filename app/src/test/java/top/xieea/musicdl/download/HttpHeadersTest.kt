package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpHeadersTest {

    @Test
    fun `control characters are replaced before the request is built`() {
        assertEquals("a b", HttpHeaders.sanitizeValue("a\nb"))
        assertEquals("a b", HttpHeaders.sanitizeValue("a\rb"))
        assertEquals("value", HttpHeaders.sanitizeValue("  value  "))
        assertFalse(HttpHeaders.sanitizeValue("a\r\nb").contains("\n"))
        assertFalse(HttpHeaders.sanitizeValue("a\r\nb").contains("\r"))
    }

    @Test
    fun `blank values are detected`() {
        assertFalse(HttpHeaders.hasValue(""))
        assertFalse(HttpHeaders.hasValue("   "))
        assertFalse(HttpHeaders.hasValue("\n"))
        assertTrue(HttpHeaders.hasValue("Mozilla/5.0"))
    }

    @Test
    fun `user agent falls back to the mobile default`() {
        assertEquals(HttpHeaders.DEFAULT_USER_AGENT, HttpHeaders.userAgent(""))
        assertEquals(HttpHeaders.DEFAULT_USER_AGENT, HttpHeaders.userAgent("  "))
        assertEquals("Custom UA", HttpHeaders.userAgent("Custom UA"))
    }

    @Test
    fun `range header value is inclusive from the offset`() {
        assertEquals("bytes=0-", HttpHeaders.rangeValue(0))
        assertEquals("bytes=123-", HttpHeaders.rangeValue(123))
        assertEquals("Range", HttpHeaders.RANGE_HEADER)
    }
}
