package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPathsTest {

    @Test
    fun `part files are named by task id`() {
        assertEquals("1.part", DownloadPaths.partFileName(1))
        assertEquals("4294967296.part", DownloadPaths.partFileName(4294967296L))
    }

    @Test
    fun `cover files are named by task id`() {
        assertEquals("7.img", DownloadPaths.coverFileName(7))
    }

    @Test
    fun `cache directories are distinct and non blank`() {
        assertTrue(DownloadPaths.PART_DIR.isNotBlank())
        assertTrue(DownloadPaths.COVER_DIR.isNotBlank())
        assertTrue(DownloadPaths.PART_DIR != DownloadPaths.COVER_DIR)
    }
}
