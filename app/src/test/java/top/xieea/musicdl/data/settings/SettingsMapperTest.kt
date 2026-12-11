package top.xieea.musicdl.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.core.model.TargetMode

class SettingsMapperTest {

    @Test
    fun `empty preferences produce the documented defaults on modern android`() {
        val settings = SettingsMapper.toSettings(SettingsMapper.Raw(), 33)
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, settings.targetMode)
        assertEquals("", settings.treeUri)
        assertEquals("", settings.targetDisplayPath)
        assertEquals(SourceIds.DEFAULT_ENABLED, settings.sources)
        assertEquals(10, settings.searchLimitPerSource)
        assertEquals(2, settings.maxConcurrentDownloads)
        assertEquals(true, settings.preferLossless)
        assertEquals(true, settings.writeLrc)
        assertEquals(true, settings.embedCover)
        assertEquals(true, settings.embedLyrics)
        assertEquals(LogLevel.INFO, settings.logLevel)
        assertEquals(0, settings.completedDownloads)
    }

    @Test
    fun `old android devices default to the legacy public folder`() {
        val settings = SettingsMapper.toSettings(SettingsMapper.Raw(), 28)
        assertEquals(TargetMode.LEGACY_PUBLIC, settings.targetMode)
    }

    @Test
    fun `saf tree selection is preserved`() {
        val settings = SettingsMapper.toSettings(
            SettingsMapper.Raw(
                targetMode = "SAF_TREE",
                treeUri = "content://tree/123",
                targetDisplayPath = "Music/Download",
            ),
            33,
        )
        assertEquals(TargetMode.SAF_TREE, settings.targetMode)
        assertEquals("content://tree/123", settings.treeUri)
        assertEquals("Music/Download", settings.targetDisplayPath)
    }

    @Test
    fun `saf mode without uri falls back and clears the stale uri`() {
        val settings = SettingsMapper.toSettings(
            SettingsMapper.Raw(targetMode = "SAF_TREE", treeUri = "  "),
            33,
        )
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, settings.targetMode)
        assertEquals("", settings.treeUri)
    }

    @Test
    fun `corrupt source names are filtered against the registry`() {
        val settings = SettingsMapper.toSettings(
            SettingsMapper.Raw(sources = setOf("qq", "kuwo", "bogus")),
            33,
        )
        assertEquals(listOf("kuwo", "qq"), settings.sources)
    }

    @Test
    fun `empty source selection falls back to the enabled default`() {
        val settings = SettingsMapper.toSettings(SettingsMapper.Raw(sources = emptySet()), 33)
        assertEquals(SourceIds.DEFAULT_ENABLED, settings.sources)
        assertEquals(SourceIds.DEFAULT_ENABLED, SettingsMapper.normalizeSources(listOf()))
    }

    @Test
    fun `source selection keeps registry order`() {
        assertEquals(
            listOf("kuwo", "netease", "migu"),
            SettingsMapper.normalizeSources(listOf("migu", "kuwo", "netease")),
        )
    }

    @Test
    fun `numeric limits are clamped`() {
        assertEquals(1, SettingsMapper.clampSearchLimit(0))
        assertEquals(1, SettingsMapper.clampSearchLimit(-10))
        assertEquals(50, SettingsMapper.clampSearchLimit(999))
        assertEquals(10, SettingsMapper.clampSearchLimit(10))
        assertEquals(1, SettingsMapper.clampConcurrentDownloads(0))
        assertEquals(6, SettingsMapper.clampConcurrentDownloads(99))
        assertEquals(2, SettingsMapper.clampConcurrentDownloads(2))
    }

    @Test
    fun `limits coming from storage are clamped too`() {
        val settings = SettingsMapper.toSettings(
            SettingsMapper.Raw(searchLimitPerSource = 0, maxConcurrentDownloads = 100),
            33,
        )
        assertEquals(1, settings.searchLimitPerSource)
        assertEquals(6, settings.maxConcurrentDownloads)
    }

    @Test
    fun `log level parsing accepts case insensitive names and rejects garbage`() {
        assertEquals(LogLevel.DEBUG, SettingsMapper.parseLogLevel("debug"))
        assertEquals(LogLevel.ERROR, SettingsMapper.parseLogLevel("ERROR"))
        assertEquals(LogLevel.INFO, SettingsMapper.parseLogLevel("GARBAGE"))
        assertEquals(LogLevel.INFO, SettingsMapper.parseLogLevel(null))
    }

    @Test
    fun `negative completed download counter is repaired`() {
        val settings = SettingsMapper.toSettings(SettingsMapper.Raw(completedDownloads = -5), 33)
        assertEquals(0, settings.completedDownloads)
    }

    @Test
    fun `toggles are read from storage`() {
        val settings = SettingsMapper.toSettings(
            SettingsMapper.Raw(
                preferLossless = false,
                writeLrc = false,
                embedCover = false,
                embedLyrics = false,
            ),
            33,
        )
        assertEquals(false, settings.preferLossless)
        assertEquals(false, settings.writeLrc)
        assertEquals(false, settings.embedCover)
        assertEquals(false, settings.embedLyrics)
    }

    @Test
    fun `normalised settings always contain at least one source`() {
        val settings = SettingsMapper.toSettings(SettingsMapper.Raw(sources = setOf("bogus")), 33)
        assertTrue(settings.sources.isNotEmpty())
        assertTrue(settings.sources.all { it in SourceIds.ALL })
    }
}
