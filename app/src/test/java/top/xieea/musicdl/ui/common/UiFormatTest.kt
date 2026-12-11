package top.xieea.musicdl.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.SourceIds
import java.time.ZoneId
import java.util.Locale

/**
 * JVM unit tests for the pure UI helpers in `ui/common`.
 *
 * These run in CI through `:app:testDebugUnitTest` and need no Android runtime:
 * they cover formatting, progress maths, status grouping and selection logic.
 */
class UiFormatTest {

    @Test
    fun `duration formats minutes and hours`() {
        assertEquals("--:--", UiFormat.duration(0))
        assertEquals("--:--", UiFormat.duration(-5))
        assertEquals("0:07", UiFormat.duration(7))
        assertEquals("3:45", UiFormat.duration(225))
        assertEquals("59:59", UiFormat.duration(3599))
        assertEquals("1:00:00", UiFormat.duration(3600))
        assertEquals("1:02:03", UiFormat.duration(3723))
    }

    @Test
    fun `bytes formats binary units`() {
        assertEquals("0 B", UiFormat.bytes(0))
        assertEquals("0 B", UiFormat.bytes(-1))
        assertEquals("1023 B", UiFormat.bytes(1023))
        assertEquals("1.0 KB", UiFormat.bytes(1024))
        assertEquals("1.5 KB", UiFormat.bytes(1536))
        assertEquals("1.0 MB", UiFormat.bytes(1024L * 1024L))
        assertEquals("12 MB", UiFormat.bytes(12L * 1024L * 1024L))
        assertEquals("1.0 GB", UiFormat.bytes(1024L * 1024L * 1024L))
    }

    @Test
    fun `speed appends per-second suffix`() {
        assertEquals("0 B/s", UiFormat.speed(0))
        assertEquals("1.0 MB/s", UiFormat.speed(1024L * 1024L))
    }

    @Test
    fun `fraction and percent are clamped`() {
        // Exact values only: no float delta overload needed.
        assertEquals(0f, UiFormat.fraction(0, 0))
        assertEquals(0f, UiFormat.fraction(5, 0))
        assertEquals(0.5f, UiFormat.fraction(50, 100))
        assertEquals(1f, UiFormat.fraction(200, 100))
        assertEquals(0, UiFormat.percent(0, 0))
        assertEquals(33, UiFormat.percent(1, 3))
        assertEquals(100, UiFormat.percent(200, 100))
    }

    @Test
    fun `timestamp uses the requested zone`() {
        assertEquals("1970-01-01 00:00", UiFormat.timestamp(0L, ZoneId.of("UTC"), Locale.US))
        assertEquals(
            "1970-01-01 08:00",
            UiFormat.timestamp(0L, ZoneId.of("Asia/Shanghai"), Locale.US),
        )
    }

    @Test
    fun `localized error falls back to the other language`() {
        val englishOnly = task(id = 1, status = DownloadStatus.FAILED, errorEn = "timeout")
        assertEquals("timeout", UiFormat.localizedError(englishOnly, chinese = true))
        assertEquals("timeout", UiFormat.localizedError(englishOnly, chinese = false))

        val chineseOnly = task(id = 2, status = DownloadStatus.FAILED, errorZh = "超时")
        assertEquals("超时", UiFormat.localizedError(chineseOnly, chinese = false))
        assertEquals("超时", UiFormat.localizedError(chineseOnly, chinese = true))
    }

    @Test
    fun `selection toggle helper adds and removes indices`() {
        assertEquals(setOf(1), UiFormat.toggleSelection(emptySet(), 1, true))
        assertEquals(setOf(1, 2), UiFormat.toggleSelection(setOf(1), 2, true))
        assertEquals(setOf(2), UiFormat.toggleSelection(setOf(1, 2), 1, false))
        assertEquals(emptySet<Int>(), UiFormat.toggleSelection(setOf(1), 1, false))
    }

    @Test
    fun `source order follows the canonical registry`() {
        assertEquals(0, UiFormat.sourceOrder(SourceIds.KUWO))
        assertEquals(SourceIds.ALL.size - 1, UiFormat.sourceOrder(SourceIds.QQ))
        assertEquals(SourceIds.ALL.size, UiFormat.sourceOrder("unknown-source"))
    }

    @Test
    fun `download status groups are exhaustive`() {
        assertEquals(DownloadGroup.ACTIVE, downloadGroupOf(DownloadStatus.QUEUED))
        assertEquals(DownloadGroup.ACTIVE, downloadGroupOf(DownloadStatus.RUNNING))
        assertEquals(DownloadGroup.ACTIVE, downloadGroupOf(DownloadStatus.PAUSED))
        assertEquals(DownloadGroup.INTERRUPTED, downloadGroupOf(DownloadStatus.INTERRUPTED))
        assertEquals(DownloadGroup.INTERRUPTED, downloadGroupOf(DownloadStatus.FAILED))
        assertEquals(DownloadGroup.COMPLETED, downloadGroupOf(DownloadStatus.COMPLETED))
        assertEquals(DownloadGroup.CANCELED, downloadGroupOf(DownloadStatus.CANCELED))
    }

    @Test
    fun `status and group labels resolve to string resources`() {
        assertEquals(R.string.downloads_status_running, statusLabelRes(DownloadStatus.RUNNING))
        assertEquals(R.string.downloads_status_completed, statusLabelRes(DownloadStatus.COMPLETED))
        assertEquals(R.string.downloads_status_failed, statusLabelRes(DownloadStatus.FAILED))
        assertEquals(R.string.downloads_status_running, downloadGroupLabelRes(DownloadGroup.ACTIVE))
        assertEquals(
            R.string.downloads_status_canceled,
            downloadGroupLabelRes(DownloadGroup.CANCELED),
        )
        assertEquals(R.string.source_kuwo, sourceNameRes(SourceIds.KUWO))
        assertEquals(R.string.source_other, sourceNameRes("nope"))
    }

    @Test
    fun `download sections are ordered by group and newest first inside a group`() {
        val tasks = listOf(
            task(id = 1, status = DownloadStatus.COMPLETED, updatedAt = 100),
            task(id = 2, status = DownloadStatus.RUNNING, updatedAt = 200),
            task(id = 3, status = DownloadStatus.COMPLETED, updatedAt = 300),
            task(id = 4, status = DownloadStatus.FAILED, updatedAt = 400),
            task(id = 5, status = DownloadStatus.CANCELED, updatedAt = 500),
            task(id = 6, status = DownloadStatus.PAUSED, updatedAt = 50),
        )
        val sections = buildDownloadSections(tasks)

        assertEquals(
            listOf(
                DownloadGroup.ACTIVE,
                DownloadGroup.INTERRUPTED,
                DownloadGroup.COMPLETED,
                DownloadGroup.CANCELED,
            ),
            sections.map { it.group },
        )
        assertEquals(listOf(2L, 6L), sections[0].tasks.map { it.id })
        assertEquals(listOf(4L), sections[1].tasks.map { it.id })
        assertEquals(listOf(3L, 1L), sections[2].tasks.map { it.id })
        assertEquals(listOf(5L), sections[3].tasks.map { it.id })
    }

    @Test
    fun `empty task list produces no sections`() {
        assertTrue(buildDownloadSections(emptyList()).isEmpty())
    }

    private fun task(
        id: Long,
        status: DownloadStatus,
        updatedAt: Long = 0L,
        errorZh: String = "",
        errorEn: String = "",
    ): DownloadTask = DownloadTask(
        id = id,
        source = SourceIds.KUWO,
        sourceId = "source-$id",
        title = "Song $id",
        artist = "Artist",
        album = "Album",
        coverUrl = "",
        ext = "mp3",
        qualityLabel = "320 kbps",
        status = status,
        progressBytes = 0L,
        totalBytes = 0L,
        bytesPerSecond = 0L,
        fileName = "song-$id.mp3",
        targetDisplayPath = "",
        errorZh = errorZh,
        errorEn = errorEn,
        createdAt = 0L,
        updatedAt = updatedAt,
        finishedAt = 0L,
    )
}
