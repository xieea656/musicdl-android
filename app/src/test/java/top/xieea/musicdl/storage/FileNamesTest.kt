package top.xieea.musicdl.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Function-logic gate for the flat-file naming rules. */
class FileNamesTest {

    @Test
    fun `illegal characters are replaced and whitespace collapsed`() {
        assertEquals("AC DC", FileNames.sanitize("AC/DC"))
        assertEquals("Back in Black", FileNames.sanitize("Back:  in? Black*"))
        assertEquals("a b", FileNames.sanitize("a\nb"))
        assertEquals("a b", FileNames.sanitize("a\u0001b"))
        assertEquals("pipe star", FileNames.sanitize("pipe|star"))
    }

    @Test
    fun `leading and trailing dots and spaces are stripped`() {
        assertEquals("Hello", FileNames.sanitize("Hello...   "))
        assertEquals("hidden", FileNames.sanitize("..hidden.."))
    }

    @Test
    fun `blank input sanitizes to empty string`() {
        assertEquals("", FileNames.sanitize(""))
        assertEquals("", FileNames.sanitize("   "))
        assertEquals("", FileNames.sanitize("/:*?"))
    }

    @Test
    fun `audio display name uses artist title and normalised extension`() {
        assertEquals(
            "AC DC - Back in Black.mp3",
            FileNames.audioDisplayName("AC/DC", "Back: in? Black*", "mp3"),
        )
        assertEquals(
            "Unknown artist - Unknown title.flac",
            FileNames.audioDisplayName("", "   ", "flac"),
        )
        assertEquals(
            "Artist - Title.mp3",
            FileNames.audioDisplayName("Artist", "Title", ".MP3"),
        )
    }

    @Test
    fun `extension normalisation is safe`() {
        assertEquals("mp3", FileNames.normalizeExtension("MP3"))
        assertEquals("flac", FileNames.normalizeExtension(".FLAC"))
        assertEquals("abc", FileNames.normalizeExtension("a b!c"))
        assertEquals("mp3", FileNames.normalizeExtension(""))
        assertEquals("mp3", FileNames.normalizeExtension(".."))
    }

    @Test
    fun `base name is truncated by utf8 byte budget without splitting characters`() {
        val longCjk = "啊".repeat(100) // 300 UTF-8 bytes
        val truncated = FileNames.sanitize(longCjk)
        assertTrue(truncated.isNotEmpty())
        assertTrue(truncated.toByteArray(Charsets.UTF_8).size <= FileNames.MAX_BASE_BYTES)
        assertEquals(0, truncated.toByteArray(Charsets.UTF_8).size % 3)
    }

    @Test
    fun `trimToUtf8Bytes respects code points`() {
        assertEquals("ab", FileNames.trimToUtf8Bytes("abc", 2))
        assertEquals("", FileNames.trimToUtf8Bytes("啊", 2))
        assertEquals("a啊", FileNames.trimToUtf8Bytes("a啊", 4))
        assertEquals("a", FileNames.trimToUtf8Bytes("a啊", 3))
        assertEquals("", FileNames.trimToUtf8Bytes("abc", 0))
    }

    @Test
    fun `splitExtension handles names with and without extension`() {
        assertEquals("song" to "mp3", FileNames.splitExtension("song.mp3"))
        assertEquals("noext" to "", FileNames.splitExtension("noext"))
        assertEquals(".hidden" to "", FileNames.splitExtension(".hidden"))
        assertEquals("a.b" to "flac", FileNames.splitExtension("a.b.flac"))
    }

    @Test
    fun `numbered appends suffix before the extension`() {
        assertEquals("A - B.mp3", FileNames.numbered("A - B.mp3", 1))
        assertEquals("A - B (2).mp3", FileNames.numbered("A - B.mp3", 2))
        assertEquals("A - B (12).mp3", FileNames.numbered("A - B.mp3", 12))
        assertEquals("noext (2)", FileNames.numbered("noext", 2))
    }

    @Test
    fun `lrc sidecar shares the audio base name`() {
        assertEquals("A - B.lrc", FileNames.lrcNameFor("A - B.mp3"))
        assertEquals("A - B (2).lrc", FileNames.lrcNameFor("A - B (2).flac"))
    }

    @Test
    fun `unique picks the next free collision suffix`() {
        val taken = mutableSetOf("A.mp3", "A (2).mp3")
        assertEquals("A (3).mp3", FileNames.unique("A.mp3") { it in taken })
        assertEquals("B.mp3", FileNames.unique("B.mp3") { it in taken })
    }

    @Test
    fun `displayNameFromPath keeps only the last segment`() {
        assertEquals(
            "Artist - Title.flac",
            FileNames.displayNameFromPath("Download/Music/Artist - Title.flac"),
        )
        assertEquals("x.mp3", FileNames.displayNameFromPath("C:\\Music\\x.mp3"))
        assertEquals("only.mp3", FileNames.displayNameFromPath("only.mp3"))
    }

    @Test
    fun `sanitizeOr always produces a usable name`() {
        assertEquals("Unknown", FileNames.sanitizeOr("", ""))
        assertEquals("Unknown artist", FileNames.sanitizeOr("", FileNames.FALLBACK_ARTIST))
        assertEquals("Real", FileNames.sanitizeOr("Real", "fallback"))
        assertFalse(FileNames.sanitizeOr("   ", "").isBlank())
    }
}
