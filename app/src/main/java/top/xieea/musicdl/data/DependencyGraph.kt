package top.xieea.musicdl.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import top.xieea.musicdl.core.AppContainer
import top.xieea.musicdl.core.contracts.DownloadRepositoryApi
import top.xieea.musicdl.core.contracts.SearchRepositoryApi
import top.xieea.musicdl.core.contracts.SettingsRepositoryApi
import top.xieea.musicdl.core.contracts.TargetStoreApi
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.RecordedSong
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchRecord
import java.io.File

/**
 * Builds the dependency container.
 *
 * NOTE: this is the wiring point owned by the data-layer workstream. The
 * placeholders below keep the skeleton compiling; they are replaced with the
 * Room + DataStore + download engine implementations.
 */
object DependencyGraph {
    fun build(application: android.app.Application): AppContainer = AppContainer(
        search = PlaceholderSearchRepository,
        downloads = PlaceholderDownloadRepository,
        settings = PlaceholderSettingsRepository,
        targetStore = PlaceholderTargetStore,
    )
}

private object PlaceholderSearchRepository : SearchRepositoryApi {
    override val history: Flow<List<SearchRecord>> = flowOf(emptyList())
    override fun songs(recordId: Long): Flow<List<RecordedSong>> = flowOf(emptyList())
    override suspend fun getRecord(recordId: Long): SearchRecord? = null
    override suspend fun search(keyword: String, sources: List<String>, limitPerSource: Int): Result<SearchRecord> =
        Result.failure(UnsupportedOperationException("data layer not implemented yet"))
    override suspend fun deleteRecord(recordId: Long) = Unit
    override suspend fun clearHistory() = Unit
}

private object PlaceholderDownloadRepository : DownloadRepositoryApi {
    override val tasks: Flow<List<DownloadTask>> = flowOf(emptyList())
    override val activeTaskCount: Flow<Int> = flowOf(0)
    override suspend fun enqueue(hit: SearchHit): Long = -1L
    override suspend fun enqueueAll(hits: List<SearchHit>): Int = 0
    override suspend fun pause(taskId: Long) = Unit
    override suspend fun resume(taskId: Long) = Unit
    override suspend fun cancel(taskId: Long) = Unit
    override suspend fun retry(taskId: Long) = Unit
    override suspend fun clearFinished() = Unit
    override suspend fun recoverOnStartup(): Int = 0
}

private object PlaceholderSettingsRepository : SettingsRepositoryApi {
    private val state = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = state
    override suspend fun snapshot(): AppSettings = state.value
    override suspend fun setSources(sources: List<String>) { state.value = state.value.copy(sources = sources) }
    override suspend fun setSearchLimitPerSource(limit: Int) { state.value = state.value.copy(searchLimitPerSource = limit) }
    override suspend fun setMaxConcurrentDownloads(limit: Int) { state.value = state.value.copy(maxConcurrentDownloads = limit) }
    override suspend fun setPreferLossless(value: Boolean) { state.value = state.value.copy(preferLossless = value) }
    override suspend fun setWriteLrc(value: Boolean) { state.value = state.value.copy(writeLrc = value) }
    override suspend fun setEmbedCover(value: Boolean) { state.value = state.value.copy(embedCover = value) }
    override suspend fun setEmbedLyrics(value: Boolean) { state.value = state.value.copy(embedLyrics = value) }
    override suspend fun setLogLevel(level: LogLevel) { state.value = state.value.copy(logLevel = level) }
    override suspend fun setTargetTree(uri: String, displayPath: String) {
        state.value = state.value.copy(treeUri = uri, targetDisplayPath = displayPath)
    }
    override suspend fun resetTargetToDefault() { state.value = state.value.copy(treeUri = "", targetDisplayPath = "") }
    override suspend fun incrementCompletedDownloads() { state.value = state.value.copy(completedDownloads = state.value.completedDownloads + 1) }
}

private object PlaceholderTargetStore : TargetStoreApi {
    override fun currentDisplayPath(): String = defaultDisplayPath()
    override fun defaultDisplayPath(): String = "Download/Music"
    override suspend fun writeFile(source: File, displayName: String, mimeType: String): Result<String> =
        Result.failure(UnsupportedOperationException("storage layer not implemented yet"))
    override suspend fun writeTextFile(displayName: String, content: String): Result<String> =
        Result.failure(UnsupportedOperationException("storage layer not implemented yet"))
    override suspend fun exportLogs(files: List<File>): Result<String> =
        Result.failure(UnsupportedOperationException("storage layer not implemented yet"))
    override suspend fun exists(displayName: String): Boolean = false
}
