package top.xieea.musicdl.data.settings

import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.core.model.TargetMode

/**
 * Pure mapping between the raw values stored in DataStore and [AppSettings].
 *
 * Keeping this Android-free lets the settings defaults / validation rules be
 * covered by JVM unit tests. All values are validated here, so a corrupt or
 * downgraded preference file can never produce an unusable runtime state.
 */
object SettingsMapper {

    const val MIN_SEARCH_LIMIT: Int = 1
    const val MAX_SEARCH_LIMIT: Int = 50
    const val MIN_CONCURRENT_DOWNLOADS: Int = 1
    const val MAX_CONCURRENT_DOWNLOADS: Int = 6

    /** Raw preference values; `null` means "not stored, use the default". */
    data class Raw(
        val targetMode: String? = null,
        val treeUri: String? = null,
        val targetDisplayPath: String? = null,
        val sources: Set<String>? = null,
        val searchLimitPerSource: Int? = null,
        val maxConcurrentDownloads: Int? = null,
        val preferLossless: Boolean? = null,
        val writeLrc: Boolean? = null,
        val embedCover: Boolean? = null,
        val embedLyrics: Boolean? = null,
        val logLevel: String? = null,
        val completedDownloads: Int? = null,
    )

    fun toSettings(raw: Raw, sdkInt: Int): AppSettings {
        val defaults = AppSettings()
        val treeUri = raw.treeUri?.trim().orEmpty()
        val mode = TargetModes.resolve(raw.targetMode, sdkInt, treeUri)
        return AppSettings(
            targetMode = mode,
            treeUri = if (mode == TargetMode.SAF_TREE) treeUri else "",
            targetDisplayPath = raw.targetDisplayPath?.trim().orEmpty(),
            sources = normalizeSources(raw.sources),
            searchLimitPerSource = clampSearchLimit(raw.searchLimitPerSource ?: defaults.searchLimitPerSource),
            maxConcurrentDownloads = clampConcurrentDownloads(
                raw.maxConcurrentDownloads ?: defaults.maxConcurrentDownloads,
            ),
            preferLossless = raw.preferLossless ?: defaults.preferLossless,
            writeLrc = raw.writeLrc ?: defaults.writeLrc,
            embedCover = raw.embedCover ?: defaults.embedCover,
            embedLyrics = raw.embedLyrics ?: defaults.embedLyrics,
            logLevel = parseLogLevel(raw.logLevel),
            completedDownloads = (raw.completedDownloads ?: defaults.completedDownloads).coerceAtLeast(0),
        )
    }

    fun normalizeSources(sources: Set<String>?): List<String> {
        if (sources == null) return SourceIds.DEFAULT_ENABLED
        return SourceIds.ALL.filter { it in sources }.ifEmpty { SourceIds.DEFAULT_ENABLED }
    }

    fun normalizeSources(sources: List<String>): List<String> {
        if (sources.isEmpty()) return SourceIds.DEFAULT_ENABLED
        return SourceIds.ALL.filter { it in sources }.ifEmpty { SourceIds.DEFAULT_ENABLED }
    }

    fun clampSearchLimit(value: Int): Int = value.coerceIn(MIN_SEARCH_LIMIT, MAX_SEARCH_LIMIT)

    fun clampConcurrentDownloads(value: Int): Int =
        value.coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)

    fun parseLogLevel(name: String?): LogLevel {
        val stored = name?.trim()?.uppercase() ?: return LogLevel.INFO
        return LogLevel.entries.firstOrNull { it.name == stored } ?: LogLevel.INFO
    }
}
