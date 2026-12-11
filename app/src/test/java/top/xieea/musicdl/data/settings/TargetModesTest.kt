package top.xieea.musicdl.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.core.model.TargetMode

class TargetModesTest {

    @Test
    fun `default target mode depends on scoped storage support`() {
        assertEquals(TargetMode.LEGACY_PUBLIC, TargetModes.defaultForSdk(26))
        assertEquals(TargetMode.LEGACY_PUBLIC, TargetModes.defaultForSdk(28))
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, TargetModes.defaultForSdk(29))
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, TargetModes.defaultForSdk(35))
    }

    @Test
    fun `mediastore mode degrades to legacy on old devices`() {
        assertEquals(
            TargetMode.LEGACY_PUBLIC,
            TargetModes.effectiveForSdk(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, 28),
        )
        assertEquals(
            TargetMode.MEDIASTORE_DOWNLOAD_MUSIC,
            TargetModes.effectiveForSdk(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, 33),
        )
        assertEquals(
            TargetMode.SAF_TREE,
            TargetModes.effectiveForSdk(TargetMode.SAF_TREE, 26),
        )
    }

    @Test
    fun `unknown stored value falls back to the platform default`() {
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, TargetModes.resolve(null, 33, ""))
        assertEquals(TargetMode.LEGACY_PUBLIC, TargetModes.resolve("GARBAGE", 28, ""))
    }

    @Test
    fun `saf mode without a picked tree falls back to the default`() {
        assertEquals(TargetMode.MEDIASTORE_DOWNLOAD_MUSIC, TargetModes.resolve("SAF_TREE", 33, ""))
        assertEquals(TargetMode.LEGACY_PUBLIC, TargetModes.resolve("SAF_TREE", 28, "  "))
        assertEquals(
            TargetMode.SAF_TREE,
            TargetModes.resolve("SAF_TREE", 33, "content://com.android.externalstorage.documents/tree/primary%3AMusic"),
        )
    }

    @Test
    fun `stored names are case insensitive`() {
        assertEquals(TargetMode.SAF_TREE, TargetModes.resolve("saf_tree", 33, "content://x"))
        assertEquals(TargetMode.LEGACY_PUBLIC, TargetModes.resolve("legacy_public", 35, ""))
    }

    @Test
    fun `settings mapper keeps the full settings model intact`() {
        val mapped = SettingsMapper.toSettings(SettingsMapper.Raw(), 33)
        assertEquals(AppSettings(), mapped)
        assertEquals(SourceIds.DEFAULT_ENABLED, mapped.sources)
        assertEquals(LogLevel.INFO, mapped.logLevel)
    }
}
