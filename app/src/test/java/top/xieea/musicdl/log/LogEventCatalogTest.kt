package top.xieea.musicdl.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mirrors the LogEvent checks of `scripts/verify_consistency.py` on the JVM so a
 * broken bilingual template fails the unit test run as well.
 */
class LogEventCatalogTest {

    private val placeholders = Regex("\\{([a-zA-Z0-9_]+)}")

    @Test
    fun `every log event has a unique upper snake case id`() {
        val ids = LogEvent.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        LogEvent.entries.forEach { event ->
            assertEquals(event.name, event.id)
            assertTrue("bad log event id: ${event.id}", Regex("[A-Z][A-Z0-9_]*").matches(event.id))
        }
    }

    @Test
    fun `every log event defines one chinese and one english template`() {
        LogEvent.entries.forEach { event ->
            assertTrue("empty zh template for ${event.id}", event.zh.isNotBlank())
            assertTrue("empty en template for ${event.id}", event.en.isNotBlank())
            assertTrue("zh template not chinese for ${event.id}", event.zh.any { it.code in 0x4E00..0x9FFF })
        }
    }

    @Test
    fun `zh and en templates use exactly the same placeholders`() {
        LogEvent.entries.forEach { event ->
            val zh = placeholders.findAll(event.zh).map { it.groupValues[1] }.toSet()
            val en = placeholders.findAll(event.en).map { it.groupValues[1] }.toSet()
            assertEquals("placeholder mismatch for ${event.id}", zh, en)
        }
    }

    @Test
    fun `download and search lifecycle events exist for the data layer`() {
        val required = setOf(
            "APP_START",
            "SEARCH_START",
            "SEARCH_DONE",
            "SEARCH_FAILED",
            "HISTORY_SAVED",
            "HISTORY_DELETED",
            "HISTORY_CLEARED",
            "RESOLVE_START",
            "RESOLVE_DONE",
            "RESOLVE_FAILED",
            "DOWNLOAD_ENQUEUED",
            "DOWNLOAD_START",
            "DOWNLOAD_PROGRESS",
            "DOWNLOAD_PAUSE",
            "DOWNLOAD_RESUME",
            "DOWNLOAD_CANCEL",
            "DOWNLOAD_DONE",
            "DOWNLOAD_FAILED",
            "DOWNLOAD_INTERRUPTED",
            "DOWNLOAD_RECOVERED",
            "DOWNLOAD_RETRY",
            "DOWNLOAD_CLEANED",
            "DOWNLOAD_SERVICE_START",
            "DOWNLOAD_SERVICE_STOP",
            "DOWNLOAD_SERVICE_START_FAILED",
            "FILE_SAVED",
            "LRC_WRITE_FAILED",
            "TARGET_DIR_CHANGED",
            "SETTING_CHANGED",
            "SETTINGS_WRITE_FAILED",
            "LOG_EXPORTED",
            "NETWORK_ERROR",
        )
        val available = LogEvent.entries.map { it.id }.toSet()
        assertEquals(emptySet<String>(), required - available)
    }

    @Test
    fun `storage and notification failures are catalogued`() {
        val available = LogEvent.entries.map { it.id }.toSet()
        assertTrue("STORAGE_PERMISSION_DENIED" in available)
        assertTrue("NOTIFICATION_PERMISSION_DENIED" in available)
        assertTrue("COVER_DOWNLOAD_FAILED" in available)
        assertTrue("LYRICS_FOUND" in available)
        assertTrue("LYRICS_MISSING" in available)
        assertTrue("TAG_START" in available)
        assertTrue("TAG_DONE" in available)
        assertTrue("TAG_FAILED" in available)
    }
}
