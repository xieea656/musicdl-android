package top.xieea.musicdl.core.contracts

import kotlinx.coroutines.flow.Flow
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.RecordedSong
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchRecord
import java.io.File

/** Reads and writes the persisted search history. */
interface SearchRepositoryApi {
    val history: Flow<List<SearchRecord>>

    fun songs(recordId: Long): Flow<List<RecordedSong>>

    suspend fun getRecord(recordId: Long): SearchRecord?

    /**
     * Runs a cross-source search through the Python engine and stores the
     * result as a new history record (every search is kept).
     */
    suspend fun search(keyword: String, sources: List<String>, limitPerSource: Int): Result<SearchRecord>

    suspend fun deleteRecord(recordId: Long)

    suspend fun clearHistory()
}

/** Queue and lifecycle control for downloads; state is persisted in Room. */
interface DownloadRepositoryApi {
    val tasks: Flow<List<DownloadTask>>

    val activeTaskCount: Flow<Int>

    /** Adds a resolved-on-demand download task and makes sure the service runs. */
    suspend fun enqueue(hit: SearchHit): Long

    suspend fun enqueueAll(hits: List<SearchHit>): Int

    suspend fun pause(taskId: Long)

    suspend fun resume(taskId: Long)

    suspend fun cancel(taskId: Long)

    suspend fun retry(taskId: Long)

    suspend fun clearFinished()

    /** Marks tasks left RUNNING by a previous process as INTERRUPTED. Returns count. */
    suspend fun recoverOnStartup(): Int
}

/** User settings (DataStore backed). */
interface SettingsRepositoryApi {
    val settings: Flow<AppSettings>

    suspend fun snapshot(): AppSettings

    suspend fun setSources(sources: List<String>)

    suspend fun setSearchLimitPerSource(limit: Int)

    suspend fun setMaxConcurrentDownloads(limit: Int)

    suspend fun setPreferLossless(value: Boolean)

    suspend fun setWriteLrc(value: Boolean)

    suspend fun setEmbedCover(value: Boolean)

    suspend fun setEmbedLyrics(value: Boolean)

    suspend fun setLogLevel(level: LogLevel)

    suspend fun setTargetTree(uri: String, displayPath: String)

    suspend fun resetTargetToDefault()

    suspend fun incrementCompletedDownloads()
}

/** Writes finished audio files (and sidecars) into the user's target folder. */
interface TargetStoreApi {
    /** Human readable path of the current target folder (e.g. Download/Music). */
    fun currentDisplayPath(): String

    fun defaultDisplayPath(): String

    /**
     * Copies [source] to the target folder using [displayName].
     * Returns the final user-visible path (or an error message).
     */
    suspend fun writeFile(source: File, displayName: String, mimeType: String): Result<String>

    /** Writes a small UTF-8 text file (e.g. `.lrc`) next to the music files. */
    suspend fun writeTextFile(displayName: String, content: String): Result<String>

    /** Exports the given log files into a visible folder. */
    suspend fun exportLogs(files: List<File>): Result<String>

    suspend fun exists(displayName: String): Boolean
}
