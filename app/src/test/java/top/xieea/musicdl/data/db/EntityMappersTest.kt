package top.xieea.musicdl.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.SearchHit

class EntityMappersTest {

    @Test
    fun `search hit round trips through the database entity including raw payload`() {
        val hit = SearchHit(
            id = "hit-1",
            source = "kuwo",
            sourceId = "42",
            title = "夜曲",
            artist = "周杰伦",
            album = "十一月的萧邦",
            durationSec = 227,
            coverUrl = "https://example.com/cover.jpg",
            year = "2005",
            qualityHint = "320kbps",
            raw = """{"rid":42,"br":320}""",
        )
        val entity = hit.toEntity(recordId = 7L, position = 3)
        assertEquals(7L, entity.recordId)
        assertEquals(3, entity.position)
        assertEquals(hit, entity.toSong().hit)
        assertEquals(7L, entity.toSong().recordId)
    }

    @Test
    fun `search record entity maps to the exposed model`() {
        val entity = SearchRecordEntity(
            id = 9L,
            keyword = "jay chou",
            createdAt = 1_700_000_000_000L,
            sources = listOf("kuwo", "qq"),
            resultCount = 17,
        )
        val record = entity.toRecord()
        assertEquals(9L, record.id)
        assertEquals("jay chou", record.keyword)
        assertEquals(1_700_000_000_000L, record.createdAt)
        assertEquals(listOf("kuwo", "qq"), record.sources)
        assertEquals(17, record.resultCount)
    }

    @Test
    fun `download task entity maps status name to the enum`() {
        assertEquals(DownloadStatus.COMPLETED, sampleEntity(status = "COMPLETED").toTask().status)
        assertEquals(DownloadStatus.RUNNING, sampleEntity(status = "RUNNING").toTask().status)
        assertEquals(DownloadStatus.PAUSED, sampleEntity(status = "PAUSED").toTask().status)
    }

    @Test
    fun `corrupt persisted status degrades to interrupted instead of crashing`() {
        assertEquals(DownloadStatus.INTERRUPTED, sampleEntity(status = "GARBAGE").toTask().status)
        assertEquals(DownloadStatus.INTERRUPTED, sampleEntity(status = "").downloadStatus)
    }

    @Test
    fun `download task entity exposes all progress fields to the ui model`() {
        val task = sampleEntity(status = "RUNNING").toTask()
        assertEquals("kuwo", task.source)
        assertEquals("42", task.sourceId)
        assertEquals("夜曲", task.title)
        assertEquals("周杰伦", task.artist)
        assertEquals("十一月的萧邦", task.album)
        assertEquals("mp3", task.ext)
        assertEquals(320, task.progressBytes.toInt())
        assertEquals(1000, task.totalBytes.toInt())
        assertEquals(64, task.bytesPerSecond.toInt())
        assertEquals("Artist - Title.mp3", task.fileName)
        assertEquals("Download/Music/Artist - Title.mp3", task.targetDisplayPath)
        assertTrue(task.errorZh.isBlank())
    }

    @Test
    fun `download task entity can rebuild the catalogue hit for a resolve call`() {
        val hit = sampleEntity(status = "QUEUED").toSearchHit()
        assertEquals("kuwo", hit.source)
        assertEquals("42", hit.sourceId)
        assertEquals("night song", hit.title)
        assertEquals("jay", hit.artist)
        assertEquals("album", hit.album)
        assertEquals(320, hit.qualityHint.toInt())
        assertEquals("""{"rid":42}""", hit.raw)
        assertEquals(227, hit.durationSec)
    }

    private fun sampleEntity(status: String): DownloadTaskEntity = DownloadTaskEntity(
        source = "kuwo",
        sourceId = "42",
        title = "夜曲",
        artist = "周杰伦",
        album = "十一月的萧邦",
        coverUrl = "https://example.com/cover.jpg",
        year = "2005",
        durationSec = 227,
        sourceRaw = """{"rid":42}""",
        ext = "mp3",
        qualityLabel = "320kbps",
        downloadUrl = "https://example.com/song.mp3",
        userAgent = "UA",
        referer = "https://example.com",
        cookies = "a=b",
        fileName = "Artist - Title.mp3",
        targetDisplayPath = "Download/Music/Artist - Title.mp3",
        status = status,
        progressBytes = 320L,
        totalBytes = 1000L,
        bytesPerSecond = 64L,
        errorZh = "",
        errorEn = "",
        createdAt = 1L,
        updatedAt = 2L,
        finishedAt = 0L,
        id = 5L,
    )
}
