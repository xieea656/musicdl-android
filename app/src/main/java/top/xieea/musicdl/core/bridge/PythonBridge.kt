package top.xieea.musicdl.core.bridge

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.xieea.musicdl.core.model.LyricsRequest
import top.xieea.musicdl.core.model.LyricsResponse
import top.xieea.musicdl.core.model.ResolvedSong
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchResponse
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.core.model.SourceInfo
import top.xieea.musicdl.core.model.TagAudioRequest
import top.xieea.musicdl.core.model.TagAudioResponse

/**
 * Thin, thread-safe facade over the embedded Python engine (`bridge.py`).
 *
 * Every method returns a typed object and never throws: surfaces become
 * `ok = false` responses with a bilingual-friendly message so the UI can show
 * a toast and the logger can persist the failure.
 */
object PythonBridge {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    /** Serialises Python calls that mutate files (tagging) or probe URLs. */
    private val heavyCallMutex = Mutex()

    @Volatile
    private var started = false

    @Volatile
    private var pythonVersion: String = ""

    fun isReady(): Boolean = started

    fun pythonVersionName(): String = pythonVersion

    /** Called once from [top.xieea.musicdl.MusicDlApp]. Safe to call repeatedly. */
    @Synchronized
    fun ensureStarted(context: Context) {
        if (started) return
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
        pythonVersion = callRaw("version").ifBlank { "unknown" }
        started = true
    }

    suspend fun search(
        keyword: String,
        sources: List<String> = SourceIds.DEFAULT_ENABLED,
        limitPerSource: Int = 10,
    ): SearchResponse = withContext(Dispatchers.IO) {
        val payload = runCatching {
            callModule("search", keyword, sources.joinToString(","), limitPerSource)
        }.getOrElse { err ->
            return@withContext SearchResponse(ok = false, keyword = keyword, message = err.message ?: err.toString())
        }
        decode<SearchResponse>(payload, SearchResponse(keyword = keyword))
    }

    suspend fun resolve(
        hit: SearchHit,
        preferLossless: Boolean = true,
    ): ResolvedSong = withContext(Dispatchers.IO) {
        val payload = runCatching {
            heavyCallMutex.withLock {
                callModule(
                    "resolve",
                    json.encodeToString(
                        ResolveRequest(
                            source = hit.source,
                            sourceId = hit.sourceId,
                            raw = hit.raw,
                            preferLossless = preferLossless,
                        )
                    ),
                )
            }
        }.getOrElse { err ->
            return@withContext ResolvedSong(ok = false, source = hit.source, sourceId = hit.sourceId, message = err.message ?: err.toString())
        }
        decode<ResolvedSong>(payload, ResolvedSong(source = hit.source, sourceId = hit.sourceId))
    }

    suspend fun fetchLyrics(request: LyricsRequest): LyricsResponse = withContext(Dispatchers.IO) {
        val payload = runCatching {
            callModule("fetch_lyrics", json.encodeToString(request))
        }.getOrElse { err ->
            return@withContext LyricsResponse(ok = false, message = err.message ?: err.toString())
        }
        decode<LyricsResponse>(payload, LyricsResponse())
    }

    suspend fun tagAudio(request: TagAudioRequest): TagAudioResponse = withContext(Dispatchers.IO) {
        val payload = runCatching {
            heavyCallMutex.withLock {
                callModule("tag_audio", json.encodeToString(request))
            }
        }.getOrElse { err ->
            return@withContext TagAudioResponse(ok = false, message = err.message ?: err.toString())
        }
        decode<TagAudioResponse>(payload, TagAudioResponse())
    }

    suspend fun probeSources(): List<SourceInfo> = withContext(Dispatchers.IO) {
        val payload = runCatching { callModule("probe_sources") }.getOrElse { return@withContext emptyList() }
        runCatching { json.decodeFromString<List<SourceInfo>>(payload) }.getOrElse { emptyList() }
    }

    /** Raw call used by the consistency checker / debugging screen. */
    fun callRaw(function: String, vararg args: Any): String = runCatching {
        callModule(function, *args)
    }.getOrElse { "" }

    private fun callModule(function: String, vararg args: Any): String {
        if (!started && !Python.isStarted()) {
            error("Python engine is not started")
        }
        val module: PyObject = Python.getInstance().getModule("bridge")
        return module.callAttr(function, *args).toString()
    }

    private inline fun <reified T> decode(payload: String, fallback: T): T =
        runCatching { json.decodeFromString<T>(payload) }.getOrElse { fallback }

    @Serializable
    private data class ResolveRequest(
        val source: String = "",
        val sourceId: String = "",
        val raw: String = "",
        val preferLossless: Boolean = true,
    )
}
