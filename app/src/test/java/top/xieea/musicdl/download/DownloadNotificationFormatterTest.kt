package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNotificationFormatterTest {

    @Test
    fun `idle notification uses the neutral title`() {
        assertEquals(DownloadNotificationFormatter.idleTitle(), DownloadNotificationFormatter.title(0, null))
        val text = DownloadNotificationFormatter.progressText(0, null)
        assertTrue(text.contains("空闲"))
        assertTrue(text.contains("Idle"))
    }

    @Test
    fun `running title contains the current song name when known`() {
        val title = DownloadNotificationFormatter.title(1, "夜曲")
        assertTrue(title.contains("夜曲"))
        assertTrue(title.contains("Downloading"))
    }

    @Test
    fun `running title falls back to the task count`() {
        val title = DownloadNotificationFormatter.title(3, "  ")
        assertTrue(title.contains("3"))
    }

    @Test
    fun `progress text contains the aggregate percentage`() {
        val text = DownloadNotificationFormatter.progressText(activeCount = 2, percent = 45, queuedCount = 0)
        assertTrue(text.contains("45%"))
        assertTrue(text.contains("2"))
    }

    @Test
    fun `queued tasks are mentioned separately`() {
        val text = DownloadNotificationFormatter.progressText(activeCount = 1, percent = 10, queuedCount = 4)
        assertTrue(text.contains("4"))
        assertTrue(text.contains("排队") || text.contains("queued"))
    }

    @Test
    fun `unknown percentage is rendered as a placeholder`() {
        val text = DownloadNotificationFormatter.progressText(1, null)
        assertTrue(text.contains("--%"))
        assertEquals("--%", DownloadNotificationFormatter.percentText(null))
        assertEquals("7%", DownloadNotificationFormatter.percentText(7))
    }

    @Test
    fun `channel and notification ids are stable constants`() {
        assertTrue(DownloadNotificationFormatter.CHANNEL_ID.isNotBlank())
        assertTrue(DownloadNotificationFormatter.NOTIFICATION_ID > 0)
        assertTrue(DownloadNotificationFormatter.channelName().isNotBlank())
        assertTrue(DownloadNotificationFormatter.channelDescription().isNotBlank())
        assertFalse(DownloadNotificationFormatter.channelName().isBlank())
    }

    @Test
    fun `notification state carries provider values through`() {
        val state = DownloadNotificationState(activeCount = 2, queuedCount = 1, percent = 50, runningTitle = "t")
        assertEquals(2, state.activeCount)
        assertEquals(1, state.queuedCount)
        assertEquals(50, state.percent)
        assertEquals("t", state.runningTitle)
        assertEquals(0, DownloadNotificationState.IDLE.activeCount)
    }

    @Test
    fun `completed text mentions the count in both languages`() {
        val text = DownloadNotificationFormatter.completedText(5)
        assertTrue(text.contains("5"))
        assertTrue(text.contains("已完成"))
        assertTrue(text.contains("Completed"))
    }
}
