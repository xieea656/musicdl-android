package top.xieea.musicdl.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MimeTypesTest {

    @Test
    fun `known audio extensions map to audio mime types`() {
        assertEquals("audio/mpeg", MimeTypes.forExtension("mp3"))
        assertEquals("audio/mpeg", MimeTypes.forExtension(".MP3"))
        assertEquals("audio/flac", MimeTypes.forExtension("flac"))
        assertEquals("audio/mp4", MimeTypes.forExtension("m4a"))
        assertEquals("audio/ogg", MimeTypes.forExtension("ogg"))
    }

    @Test
    fun `unknown and blank extensions fall back to octet stream`() {
        assertEquals(MimeTypes.FALLBACK, MimeTypes.forExtension("xyz"))
        assertEquals(MimeTypes.FALLBACK, MimeTypes.forExtension(""))
    }

    @Test
    fun `isAudio only accepts audio mime types`() {
        assertTrue(MimeTypes.isAudio("audio/mpeg"))
        assertFalse(MimeTypes.isAudio("image/jpeg"))
        assertFalse(MimeTypes.isAudio(MimeTypes.FALLBACK))
    }
}
