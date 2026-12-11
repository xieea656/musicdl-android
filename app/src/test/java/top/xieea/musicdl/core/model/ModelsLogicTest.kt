package top.xieea.musicdl.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Function-logic gate for the source registry and download status machine.
 * Runs on the JVM in CI (no Android runtime required).
 */
class ModelsLogicTest {

    @Test
    fun `default sources are a subset of all sources`() {
        assertTrue(SourceIds.ALL.containsAll(SourceIds.DEFAULT_ENABLED))
        assertTrue(SourceIds.DEFAULT_ENABLED.isNotEmpty())
    }

    @Test
    fun `source ids are unique and lower case`() {
        assertEquals(SourceIds.ALL.size, SourceIds.ALL.toSet().size)
        SourceIds.ALL.forEach { id ->
            assertEquals(id.lowercase(), id)
        }
    }

    @Test
    fun `download status terminal states`() {
        assertTrue(DownloadStatus.COMPLETED.isTerminal)
        assertTrue(DownloadStatus.CANCELED.isTerminal)
        assertTrue(!DownloadStatus.RUNNING.isTerminal)
        assertTrue(!DownloadStatus.PAUSED.isTerminal)
        assertTrue(!DownloadStatus.INTERRUPTED.isTerminal)
    }

    @Test
    fun `download status active states`() {
        assertTrue(DownloadStatus.QUEUED.isActive)
        assertTrue(DownloadStatus.RUNNING.isActive)
        assertTrue(!DownloadStatus.INTERRUPTED.isActive)
        assertTrue(!DownloadStatus.PAUSED.isActive)
    }

    @Test
    fun `download status round trips through name`() {
        DownloadStatus.entries.forEach { status ->
            assertEquals(status, DownloadStatus.fromName(status.name))
        }
        // Unknown/corrupt DB values must degrade to INTERRUPTED, not crash.
        assertEquals(DownloadStatus.INTERRUPTED, DownloadStatus.fromName("GARBAGE"))
        assertEquals(DownloadStatus.INTERRUPTED, DownloadStatus.fromName(null))
    }
}
