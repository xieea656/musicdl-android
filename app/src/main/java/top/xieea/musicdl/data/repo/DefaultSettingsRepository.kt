package top.xieea.musicdl.data.repo

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import top.xieea.musicdl.core.contracts.SettingsRepositoryApi
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.TargetMode
import top.xieea.musicdl.data.TargetConfig
import top.xieea.musicdl.data.settings.SettingsMapper
import top.xieea.musicdl.data.settings.TargetModes
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent
import top.xieea.musicdl.storage.TargetPaths
import java.io.IOException

/** One DataStore file for the whole app; created lazily on first access. */
private val Context.musicDlSettingsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "musicdl_settings")

private object SettingsKeys {
    val TARGET_MODE = stringPreferencesKey("target_mode")
    val TREE_URI = stringPreferencesKey("tree_uri")
    val TARGET_DISPLAY_PATH = stringPreferencesKey("target_display_path")
    val SOURCES = stringSetPreferencesKey("sources")
    val SEARCH_LIMIT = intPreferencesKey("search_limit_per_source")
    val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
    val PREFER_LOSSLESS = booleanPreferencesKey("prefer_lossless")
    val WRITE_LRC = booleanPreferencesKey("write_lrc")
    val EMBED_COVER = booleanPreferencesKey("embed_cover")
    val EMBED_LYRICS = booleanPreferencesKey("embed_lyrics")
    val LOG_LEVEL = stringPreferencesKey("log_level")
    val COMPLETED_DOWNLOADS = intPreferencesKey("completed_downloads")
}

/**
 * DataStore-backed settings.
 *
 * Every write is validated through [SettingsMapper] and logged with
 * [LogEvent.SETTING_CHANGED] (and [LogEvent.TARGET_DIR_CHANGED] for the target
 * folder), so the bilingual log files explain user-visible changes.
 *
 * [targetConfig] is updated synchronously after a successful target change so
 * the download engine sees the new folder without waiting for the flow to be
 * re-collected.
 */
class DefaultSettingsRepository(
    private val context: Context,
    private val targetConfig: TargetConfig? = null,
) : SettingsRepositoryApi {

    private val store: DataStore<Preferences>
        get() = context.musicDlSettingsDataStore

    override val settings: Flow<AppSettings> = store.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { preferences -> SettingsMapper.toSettings(preferences.toRaw(), Build.VERSION.SDK_INT) }
        .distinctUntilChanged()

    override suspend fun snapshot(): AppSettings = settings.first()

    override suspend fun setSources(sources: List<String>) {
        val normalized = SettingsMapper.normalizeSources(sources)
        write(KEY_SOURCES, normalized.joinToString(",")) { prefs ->
            prefs[SettingsKeys.SOURCES] = normalized.toSet()
        }
    }

    override suspend fun setSearchLimitPerSource(limit: Int) {
        val value = SettingsMapper.clampSearchLimit(limit)
        write(KEY_SEARCH_LIMIT, value.toString()) { prefs ->
            prefs[SettingsKeys.SEARCH_LIMIT] = value
        }
    }

    override suspend fun setMaxConcurrentDownloads(limit: Int) {
        val value = SettingsMapper.clampConcurrentDownloads(limit)
        write(KEY_MAX_CONCURRENT, value.toString()) { prefs ->
            prefs[SettingsKeys.MAX_CONCURRENT] = value
        }
    }

    override suspend fun setPreferLossless(value: Boolean) {
        write(KEY_PREFER_LOSSLESS, value.toString()) { prefs ->
            prefs[SettingsKeys.PREFER_LOSSLESS] = value
        }
    }

    override suspend fun setWriteLrc(value: Boolean) {
        write(KEY_WRITE_LRC, value.toString()) { prefs ->
            prefs[SettingsKeys.WRITE_LRC] = value
        }
    }

    override suspend fun setEmbedCover(value: Boolean) {
        write(KEY_EMBED_COVER, value.toString()) { prefs ->
            prefs[SettingsKeys.EMBED_COVER] = value
        }
    }

    override suspend fun setEmbedLyrics(value: Boolean) {
        write(KEY_EMBED_LYRICS, value.toString()) { prefs ->
            prefs[SettingsKeys.EMBED_LYRICS] = value
        }
    }

    override suspend fun setLogLevel(level: LogLevel) {
        val saved = write(KEY_LOG_LEVEL, level.name) { prefs ->
            prefs[SettingsKeys.LOG_LEVEL] = level.name
        }
        if (saved) {
            BilingualLog.setLevel(level)
        }
    }

    override suspend fun setTargetTree(uri: String, displayPath: String) {
        val mode = TargetMode.SAF_TREE
        val saved = write(KEY_TARGET_MODE, "$mode|$displayPath") { prefs ->
            prefs[SettingsKeys.TARGET_MODE] = mode.name
            prefs[SettingsKeys.TREE_URI] = uri
            prefs[SettingsKeys.TARGET_DISPLAY_PATH] = displayPath
        }
        if (saved) {
            targetConfig?.update(mode, uri, displayPath)
            // Persist the read/write grant immediately, otherwise the folder is
            // unusable after the next process restart until the user picks it again.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            BilingualLog.i(LogEvent.TARGET_DIR_CHANGED, "mode" to mode.name, "path" to displayPath)
        }
    }

    override suspend fun resetTargetToDefault() {
        val mode = TargetModes.defaultForSdk(Build.VERSION.SDK_INT)
        val saved = write(KEY_TARGET_MODE, mode.name) { prefs ->
            prefs[SettingsKeys.TARGET_MODE] = mode.name
            prefs[SettingsKeys.TREE_URI] = ""
            prefs[SettingsKeys.TARGET_DISPLAY_PATH] = ""
        }
        if (saved) {
            targetConfig?.update(mode, "", TargetPaths.DEFAULT_DISPLAY_PATH)
            BilingualLog.i(
                LogEvent.TARGET_DIR_CHANGED,
                "mode" to mode.name,
                "path" to TargetPaths.DEFAULT_DISPLAY_PATH,
            )
        }
    }

    override suspend fun incrementCompletedDownloads() {
        val result = runCatching {
            store.edit { prefs ->
                val current = prefs[SettingsKeys.COMPLETED_DOWNLOADS] ?: 0
                prefs[SettingsKeys.COMPLETED_DOWNLOADS] = current + 1
            }
        }
        result.onFailure { error ->
            BilingualLog.exception(
                LogEvent.SETTINGS_WRITE_FAILED,
                error,
                "key" to KEY_COMPLETED_DOWNLOADS,
                "error" to (error.message ?: error.javaClass.simpleName),
            )
        }
        BilingualLog.d(LogEvent.SETTING_CHANGED, "key" to KEY_COMPLETED_DOWNLOADS, "value" to "+1")
    }

    /**
     * Persists [block] and logs the change. Returns `true` when the preference
     * file was written (DataStore writes only fail on I/O errors).
     */
    private suspend fun write(key: String, value: String, block: (MutablePreferences) -> Unit): Boolean {
        val result = runCatching { store.edit { prefs -> block(prefs) } }
        return result.fold(
            onSuccess = {
                BilingualLog.d(LogEvent.SETTING_CHANGED, "key" to key, "value" to value)
                true
            },
            onFailure = { error ->
                BilingualLog.exception(
                    LogEvent.SETTINGS_WRITE_FAILED,
                    error,
                    "key" to key,
                    "error" to (error.message ?: error.javaClass.simpleName),
                )
                false
            },
        )
    }

    private fun Preferences.toRaw(): SettingsMapper.Raw = SettingsMapper.Raw(
        targetMode = this[SettingsKeys.TARGET_MODE],
        treeUri = this[SettingsKeys.TREE_URI],
        targetDisplayPath = this[SettingsKeys.TARGET_DISPLAY_PATH],
        sources = this[SettingsKeys.SOURCES],
        searchLimitPerSource = this[SettingsKeys.SEARCH_LIMIT],
        maxConcurrentDownloads = this[SettingsKeys.MAX_CONCURRENT],
        preferLossless = this[SettingsKeys.PREFER_LOSSLESS],
        writeLrc = this[SettingsKeys.WRITE_LRC],
        embedCover = this[SettingsKeys.EMBED_COVER],
        embedLyrics = this[SettingsKeys.EMBED_LYRICS],
        logLevel = this[SettingsKeys.LOG_LEVEL],
        completedDownloads = this[SettingsKeys.COMPLETED_DOWNLOADS],
    )

    private companion object {
        const val KEY_SOURCES = "sources"
        const val KEY_SEARCH_LIMIT = "search_limit_per_source"
        const val KEY_MAX_CONCURRENT = "max_concurrent_downloads"
        const val KEY_PREFER_LOSSLESS = "prefer_lossless"
        const val KEY_WRITE_LRC = "write_lrc"
        const val KEY_EMBED_COVER = "embed_cover"
        const val KEY_EMBED_LYRICS = "embed_lyrics"
        const val KEY_LOG_LEVEL = "log_level"
        const val KEY_TARGET_MODE = "target_mode"
        const val KEY_COMPLETED_DOWNLOADS = "completed_downloads"
    }
}
