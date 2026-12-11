package top.xieea.musicdl.core.model

import kotlinx.serialization.Serializable

/**
 * Stable source identifiers. These strings are part of the Kotlin <-> Python
 * bridge contract (see docs/bridge-schema.json) and must not be renamed.
 */
object SourceIds {
    const val KUWO = "kuwo"
    const val KUGOU = "kugou"
    const val NETEASE = "netease"
    const val QIANQIAN = "qianqian"
    const val MIGU = "migu"
    const val QQ = "qq"

    val ALL: List<String> = listOf(KUWO, KUGOU, NETEASE, QIANQIAN, MIGU, QQ)

    /** Sources enabled by default. QQ music is kept switchable but off by default. */
    val DEFAULT_ENABLED: List<String> = listOf(KUWO, KUGOU, NETEASE, QIANQIAN, MIGU)
}

/** One catalogue hit returned by the Python search layer. */
@Serializable
data class SearchHit(
    val id: String = "",
    val source: String = "",
    val sourceId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSec: Int = 0,
    val coverUrl: String = "",
    val year: String = "",
    val qualityHint: String = "",
    /** Opaque source-specific catalogue record (JSON string) used to resolve the download URL later. */
    val raw: String = "",
)

@Serializable
data class SearchError(
    val source: String = "",
    val message: String = "",
)

@Serializable
data class SearchResponse(
    val ok: Boolean = false,
    val keyword: String = "",
    val results: List<SearchHit> = emptyList(),
    val errors: List<SearchError> = emptyList(),
    val elapsedMs: Long = 0L,
    val message: String = "",
)

@Serializable
data class DownloadHeaders(
    val userAgent: String = "",
    val referer: String = "",
    val cookies: String = "",
)

/** Result of resolving a catalogue hit into a concrete audio file. */
@Serializable
data class ResolvedSong(
    val ok: Boolean = false,
    val message: String = "",
    val source: String = "",
    val sourceId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    /** Audio extension without the dot: mp3, flac, m4a, ... */
    val ext: String = "",
    val qualityLabel: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val fileSizeBytes: Long = 0L,
    val durationSec: Int = 0,
    val downloadUrl: String = "",
    val headers: DownloadHeaders = DownloadHeaders(),
    val coverUrl: String = "",
    /** LRC text, may be empty. */
    val lyric: String = "",
    val lyricProvider: String = "",
    /** Whether the Python layer validated the URL (content type / size probe). */
    val validated: Boolean = false,
)

@Serializable
data class LyricsRequest(
    val source: String = "",
    val sourceId: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val raw: String = "",
)

@Serializable
data class LyricsResponse(
    val ok: Boolean = false,
    val lyrics: String = "",
    val provider: String = "",
    val message: String = "",
)

@Serializable
data class TagAudioRequest(
    val path: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val trackNumber: String = "",
    val year: String = "",
    val source: String = "",
    val comment: String = "",
    /** Local cover image path already downloaded by the Kotlin layer (empty = skip). */
    val coverPath: String = "",
    /** LRC text to embed (empty = skip). */
    val lyrics: String = "",
)

@Serializable
data class TagAudioResponse(
    val ok: Boolean = false,
    val message: String = "",
    val ext: String = "",
    val embedded: List<String> = emptyList(),
)

@Serializable
data class SourceInfo(
    val id: String = "",
    val name: String = "",
    val capabilities: List<String> = emptyList(),
    val notes: String = "",
)

/** Download lifecycle. Stored in Room as its name, so do not rename. */
enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    INTERRUPTED,
    FAILED,
    CANCELED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELED

    val isActive: Boolean
        get() = this == QUEUED || this == RUNNING

    companion object {
        fun fromName(name: String?): DownloadStatus =
            entries.firstOrNull { it.name == name } ?: INTERRUPTED
    }
}

/** Persisted search record (one per search action). */
data class SearchRecord(
    val id: Long,
    val keyword: String,
    val createdAt: Long,
    val sources: List<String>,
    val resultCount: Int,
)

/** Persisted search result with the opaque `raw` payload needed to resolve it later. */
data class RecordedSong(
    val id: Long,
    val recordId: Long,
    val hit: SearchHit,
)

/** Download task as exposed to the UI. */
data class DownloadTask(
    val id: Long,
    val source: String,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val ext: String,
    val qualityLabel: String,
    val status: DownloadStatus,
    val progressBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val fileName: String,
    val targetDisplayPath: String,
    val errorZh: String,
    val errorEn: String,
    val createdAt: Long,
    val updatedAt: Long,
    val finishedAt: Long,
)

enum class TargetMode {
    /** Default: MediaStore "Download/Music" collection (API 29+). */
    MEDIASTORE_DOWNLOAD_MUSIC,

    /** User-picked folder through the Storage Access Framework. */
    SAF_TREE,

    /** Pre-scoped-storage public directory, used on API 26-28. */
    LEGACY_PUBLIC,
}

enum class LogLevel { ERROR, WARN, INFO, DEBUG }

data class AppSettings(
    val targetMode: TargetMode = TargetMode.MEDIASTORE_DOWNLOAD_MUSIC,
    val treeUri: String = "",
    val targetDisplayPath: String = "",
    val sources: List<String> = SourceIds.DEFAULT_ENABLED,
    val searchLimitPerSource: Int = 10,
    val maxConcurrentDownloads: Int = 2,
    val preferLossless: Boolean = true,
    val writeLrc: Boolean = true,
    val embedCover: Boolean = true,
    val embedLyrics: Boolean = true,
    val logLevel: LogLevel = LogLevel.INFO,
    val completedDownloads: Int = 0,
)
