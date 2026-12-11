package top.xieea.musicdl.download

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.xieea.musicdl.core.bridge.PythonBridge
import top.xieea.musicdl.core.contracts.DownloadRepositoryApi
import top.xieea.musicdl.core.contracts.SettingsRepositoryApi
import top.xieea.musicdl.core.contracts.TargetStoreApi
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.DownloadHeaders
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.LyricsRequest
import top.xieea.musicdl.core.model.ResolvedSong
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.TagAudioRequest
import top.xieea.musicdl.data.db.DownloadDao
import top.xieea.musicdl.data.db.DownloadTaskEntity
import top.xieea.musicdl.data.db.downloadStatus
import top.xieea.musicdl.data.db.toSearchHit
import top.xieea.musicdl.data.db.toTask
import top.xieea.musicdl.data.settings.SettingsMapper
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent
import top.xieea.musicdl.storage.FileNames
import top.xieea.musicdl.storage.MimeTypes
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Download queue and streaming engine.
 *
 * Responsibilities:
 *  - persist every task in Room (the DB is the source of truth, so the UI can
 *    leave the downloads page and the service can keep working);
 *  - start/stop the foreground [DownloadService] depending on whether work is
 *    left, respecting `maxConcurrentDownloads` from settings;
 *  - resolve through [PythonBridge], stream to a `.part` cache file with Range
 *    resume, tag the file, then publish it through [TargetStoreApi];
 *  - never crash when Python is unavailable: the task fails with a bilingual
 *    error instead of queueing forever.
 */
class DownloadEngine(
    private val context: Context,
    private val dao: DownloadDao,
    private val settings: SettingsRepositoryApi,
    private val targetStore: TargetStoreApi,
    private val scope: CoroutineScope,
) : DownloadRepositoryApi {

    private val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val partDir: File = File(context.cacheDir, DownloadPaths.PART_DIR)
    private val coverDir: File = File(context.cacheDir, DownloadPaths.COVER_DIR)

    private val jobs = ConcurrentHashMap<Long, Job>()
    private val trigger = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var settingsCache: AppSettings = AppSettings()

    @Volatile
    private var serviceRef: DownloadService? = null

    @Volatile
    private var lastNotificationAtMs: Long = 0L

    @Volatile
    private var lastServiceStartAttemptMs: Long = 0L

    @Volatile
    private var serviceStartFailureLogged: Boolean = false

    @Volatile
    private var serviceRetryScheduled: Boolean = false

    init {
        partDir.mkdirs()
        coverDir.mkdirs()
        scope.launch { consumeTriggers() }
        scope.launch { observeSettings() }
    }

    override val tasks: Flow<List<DownloadTask>> =
        dao.tasksFlow().map { entities -> entities.map { it.toTask() } }

    override val activeTaskCount: Flow<Int> = dao.activeCountFlow()

    // ------------------------------------------------------------ repository

    override suspend fun enqueue(hit: SearchHit): Long {
        val id = insertTask(hit)
        BilingualLog.i(
            LogEvent.DOWNLOAD_ENQUEUED,
            "taskId" to id.toString(),
            "title" to displayTitle(hit.title, hit.sourceId),
            "source" to hit.source,
        )
        ensureService()
        trigger.trySend(Unit)
        return id
    }

    override suspend fun enqueueAll(hits: List<SearchHit>): Int {
        if (hits.isEmpty()) return 0
        var inserted = 0
        hits.forEach { hit ->
            val id = runCatching { insertTask(hit) }.getOrElse { error ->
                BilingualLog.exception(
                    LogEvent.DOWNLOAD_FAILED,
                    error,
                    "taskId" to "0",
                    "title" to hit.title,
                    "error" to (error.message ?: error.javaClass.simpleName),
                )
                return@forEach
            }
            inserted++
            BilingualLog.i(
                LogEvent.DOWNLOAD_ENQUEUED,
                "taskId" to id.toString(),
                "title" to displayTitle(hit.title, hit.sourceId),
                "source" to hit.source,
            )
        }
        if (inserted > 0) {
            ensureService()
            trigger.trySend(Unit)
        }
        return inserted
    }

    override suspend fun pause(taskId: Long) {
        val task = dao.task(taskId) ?: return
        if (!DownloadStateMachine.canPause(task.downloadStatus)) return
        if (dao.markPaused(taskId, System.currentTimeMillis()) == 0) return
        BilingualLog.i(LogEvent.DOWNLOAD_PAUSE, "taskId" to taskId.toString())
        jobs[taskId]?.cancel()
        refreshNotification(force = true)
        trigger.trySend(Unit)
    }

    override suspend fun resume(taskId: Long) {
        val task = dao.task(taskId) ?: return
        if (!DownloadStateMachine.canResume(task.downloadStatus)) return
        if (dao.requeue(taskId, System.currentTimeMillis()) == 0) return
        BilingualLog.i(
            LogEvent.DOWNLOAD_RESUME,
            "taskId" to taskId.toString(),
            "offsetBytes" to partFile(taskId).length().toString(),
        )
        ensureService()
        trigger.trySend(Unit)
    }

    override suspend fun cancel(taskId: Long) {
        val task = dao.task(taskId) ?: return
        if (!DownloadStateMachine.canCancel(task.downloadStatus)) return
        if (dao.markCanceled(taskId, System.currentTimeMillis()) == 0) return
        BilingualLog.i(LogEvent.DOWNLOAD_CANCEL, "taskId" to taskId.toString())
        jobs[taskId]?.cancel()
        partFile(taskId).delete()
        coverFile(taskId).delete()
        refreshNotification(force = true)
        trigger.trySend(Unit)
    }

    override suspend fun retry(taskId: Long) {
        val task = dao.task(taskId) ?: return
        if (!DownloadStateMachine.canRetry(task.downloadStatus)) {
            // Retrying a paused/interrupted task is the same as resuming it.
            if (DownloadStateMachine.canResume(task.downloadStatus)) {
                resume(taskId)
            }
            return
        }
        if (dao.resetForRetry(taskId, System.currentTimeMillis()) == 0) return
        partFile(taskId).delete()
        coverFile(taskId).delete()
        BilingualLog.i(
            LogEvent.DOWNLOAD_RETRY,
            "taskId" to taskId.toString(),
            "title" to displayTitle(task.title, task.sourceId),
        )
        ensureService()
        trigger.trySend(Unit)
    }

    override suspend fun clearFinished() {
        val removed = dao.deleteFinished()
        BilingualLog.i(LogEvent.DOWNLOAD_CLEANED, "count" to removed.toString())
    }

    override suspend fun recoverOnStartup(): Int {
        val interrupted = dao.markAllInterrupted(System.currentTimeMillis())
        pruneOrphanCacheFiles()
        // Tasks that were still QUEUED when the process died should keep going:
        // the contract is "service runs while active tasks exist".
        if (runCatching { dao.activeCount() }.getOrDefault(0) > 0) {
            ensureService()
            trigger.trySend(Unit)
        }
        return interrupted
    }

    // ----------------------------------------------------- service lifecycle

    /** Called by [DownloadService] once it is in the foreground. */
    fun onServiceStarted(service: DownloadService) {
        serviceRef = service
        serviceStartFailureLogged = false
        BilingualLog.i(LogEvent.DOWNLOAD_SERVICE_START, "active" to jobs.size.toString())
        trigger.trySend(Unit)
    }

    /** Called from [DownloadService.onDestroy]. */
    fun onServiceDestroyed(service: DownloadService) {
        if (serviceRef === service) {
            serviceRef = null
        }
        val runningIds = jobs.keys.toList()
        runningIds.forEach { id -> jobs[id]?.cancel() }
        trigger.trySend(Unit)
    }

    /**
     * Starts the foreground service unless it is already running.
     *
     * If the platform refuses the start (for example a background FGS start
     * restriction on Android 12+) a delayed retry is scheduled, so queued tasks
     * can never sit idle forever without the user seeing a failure. The error is
     * logged once per failure burst to keep the bilingual log readable.
     */
    private fun ensureService() {
        if (serviceRef != null) return
        val now = System.currentTimeMillis()
        if (now - lastServiceStartAttemptMs < SERVICE_START_RETRY_MS) return
        lastServiceStartAttemptMs = now
        runCatching { DownloadService.start(context) }
            .onSuccess { serviceStartFailureLogged = false }
            .onFailure { error ->
                if (!serviceStartFailureLogged) {
                    serviceStartFailureLogged = true
                    BilingualLog.exception(
                        LogEvent.DOWNLOAD_SERVICE_START_FAILED,
                        error,
                        "error" to (error.message ?: error.javaClass.simpleName),
                    )
                }
                scheduleServiceRetry()
            }
    }

    private fun scheduleServiceRetry() {
        if (serviceRetryScheduled) return
        serviceRetryScheduled = true
        scope.launch {
            delay(SERVICE_START_RETRY_MS)
            serviceRetryScheduled = false
            trigger.trySend(Unit)
        }
    }

    // -------------------------------------------------------------- scheduler

    private suspend fun observeSettings() {
        try {
            settings.settings.collect { value ->
                settingsCache = value
                trigger.trySend(Unit)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            BilingualLog.exception(
                LogEvent.APP_CRASH,
                error,
                "thread" to "download-settings",
                "error" to (error.message ?: error.javaClass.simpleName),
            )
        }
    }

    private suspend fun consumeTriggers() {
        while (true) {
            trigger.receive()
            try {
                scheduleReady()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                BilingualLog.exception(
                    LogEvent.APP_CRASH,
                    error,
                    "thread" to "download-scheduler",
                    "error" to (error.message ?: error.javaClass.simpleName),
                )
            }
        }
    }

    private suspend fun scheduleReady() {
        val active = dao.activeCount()
        if (active <= 0) {
            if (jobs.isEmpty()) {
                serviceRef?.requestStop()
            }
            refreshNotification(force = true)
            return
        }
        if (serviceRef == null) {
            ensureService()
            if (serviceRef == null) {
                // The service may still be starting; try again shortly.
                scheduleServiceRetry()
            }
            refreshNotification(force = true)
            return
        }
        val maxConcurrent = settingsCache.maxConcurrentDownloads
            .coerceIn(SettingsMapper.MIN_CONCURRENT_DOWNLOADS, SettingsMapper.MAX_CONCURRENT_DOWNLOADS)
        while (jobs.size < maxConcurrent) {
            val next = dao.nextQueued() ?: break
            val claimed = dao.claimQueued(next.id, System.currentTimeMillis())
            if (claimed == 0) continue
            val job = scope.launch {
                try {
                    runTask(next.id)
                } finally {
                    jobs.remove(next.id)
                    trigger.trySend(Unit)
                }
            }
            jobs[next.id] = job
        }
        refreshNotification(force = false)
    }

    // ------------------------------------------------------------------ task

    private suspend fun runTask(taskId: Long) {
        try {
            executeTask(taskId)
        } catch (cancel: CancellationException) {
            handleCancellation(taskId)
            throw cancel
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            failTask(taskId, DownloadErrors.fromThrowable(error))
        }
        refreshNotification(force = true)
    }

    private suspend fun executeTask(taskId: Long) {
        var task = dao.task(taskId) ?: return
        if (task.downloadStatus != DownloadStatus.RUNNING) return
        val startedAt = System.currentTimeMillis()
        BilingualLog.i(
            LogEvent.DOWNLOAD_START,
            "taskId" to taskId.toString(),
            "title" to displayTitle(task.title, task.sourceId),
        )

        // 1) The embedded engine is required for resolving and tagging.
        if (!awaitPythonReady()) {
            failTask(taskId, DownloadErrors.pythonNotReady())
            return
        }

        // 2) Resolve the catalogue hit into a concrete download URL.
        val snapshot = currentSettings()
        val hit = task.toSearchHit()
        BilingualLog.i(
            LogEvent.RESOLVE_START,
            "source" to task.source,
            "title" to task.title,
            "artist" to task.artist,
        )
        val resolved = PythonBridge.resolve(hit, snapshot.preferLossless)
        if (!resolved.ok || resolved.downloadUrl.isBlank()) {
            val reason = resolved.message.ifBlank { "the resolver returned no download URL" }
            BilingualLog.e(
                LogEvent.RESOLVE_FAILED,
                "title" to task.title,
                "source" to task.source,
                "error" to reason,
            )
            failTask(taskId, DownloadErrors.resolveFailed(reason))
            return
        }
        BilingualLog.i(
            LogEvent.RESOLVE_DONE,
            "title" to resolved.title.ifBlank { task.title },
            "ext" to resolved.ext,
            "quality" to resolved.qualityLabel,
            "sizeBytes" to resolved.fileSizeBytes.toString(),
            "bitrate" to resolved.bitrateKbps.toString(),
        )
        dao.updateResolved(
            id = taskId,
            ext = resolved.ext,
            quality = resolved.qualityLabel,
            url = resolved.downloadUrl,
            userAgent = resolved.headers.userAgent,
            referer = resolved.headers.referer,
            cookies = resolved.headers.cookies,
            totalBytes = resolved.fileSizeBytes,
            coverUrl = resolved.coverUrl,
            now = System.currentTimeMillis(),
        )
        task = dao.task(taskId) ?: return

        // 3) Stream the audio file into the cache.
        val part = partFile(taskId)
        val downloadedBytes = downloadAudio(taskId, resolved, part)

        // 4) Cover art, lyrics and tags.
        val taskSettings = currentSettings()
        val cover = if (taskSettings.embedCover) downloadCover(taskId, resolved, task) else null
        val lyrics = fetchLyricsIfNeeded(task, resolved, taskSettings)
        tagAudioFile(taskId, task, resolved, part, cover, lyrics, taskSettings)

        // 5) Publish into the user-visible target folder.
        val extension = resolved.ext
            .ifBlank { FileNames.splitExtension(task.fileName).second }
            .ifBlank { FileNames.DEFAULT_EXTENSION }
        val displayName = FileNames.audioDisplayName(
            artist = resolved.artist.ifBlank { task.artist },
            title = resolved.title.ifBlank { task.title },
            ext = extension,
        )
        val written = targetStore.writeFile(part, displayName, MimeTypes.forExtension(extension))
        val failure = written.exceptionOrNull()
        if (failure != null) {
            failTask(taskId, DownloadErrors.fromThrowable(failure))
            return
        }
        val finalPath = written.getOrThrow()
        val finalName = FileNames.displayNameFromPath(finalPath)
        val finalSize = if (part.exists()) part.length() else downloadedBytes
        BilingualLog.i(LogEvent.FILE_SAVED, "path" to finalPath)

        if (taskSettings.writeLrc && lyrics.isNotBlank()) {
            val lrcResult = targetStore.writeTextFile(FileNames.lrcNameFor(finalName), lyrics)
            lrcResult.onSuccess { lrcPath -> BilingualLog.i(LogEvent.FILE_SAVED, "path" to lrcPath) }
            lrcResult.onFailure { error ->
                BilingualLog.w(
                    LogEvent.LRC_WRITE_FAILED,
                    "taskId" to taskId.toString(),
                    "error" to (error.message ?: error.javaClass.simpleName),
                )
            }
        }

        part.delete()
        cover?.delete()
        val completed = dao.markCompleted(
            id = taskId,
            size = finalSize,
            fileName = finalName,
            targetPath = finalPath,
            now = System.currentTimeMillis(),
        )
        if (completed > 0) {
            runCatching { settings.incrementCompletedDownloads() }
            BilingualLog.i(
                LogEvent.DOWNLOAD_DONE,
                "taskId" to taskId.toString(),
                "title" to displayTitle(task.title, task.sourceId),
                "file" to finalPath,
                "sizeBytes" to finalSize.toString(),
                "elapsed" to (System.currentTimeMillis() - startedAt).toString(),
            )
        } else {
            BilingualLog.w(
                LogEvent.DOWNLOAD_INTERRUPTED,
                "taskId" to taskId.toString(),
                "reason" to "the task was cancelled or paused while finishing",
            )
        }
    }

    // --------------------------------------------------------------- streaming

    private suspend fun downloadAudio(
        taskId: Long,
        resolved: ResolvedSong,
        part: File,
    ): Long {
        var url = resolved.downloadUrl
        var headers = resolved.headers
        var lastError: Throwable? = null
        for (attempt in 1..MAX_AUDIO_ATTEMPTS) {
            try {
                return streamToPart(taskId, url, headers, part, resolved.fileSizeBytes)
            } catch (error: DownloadHttpException) {
                lastError = error
                val retryable = error.statusCode in RETRYABLE_HTTP_CODES && attempt < MAX_AUDIO_ATTEMPTS
                if (!retryable) throw error
                // The URL most likely expired (signed links do); resolve a fresh one.
                BilingualLog.w(
                    LogEvent.NETWORK_ERROR,
                    "url" to url,
                    "code" to error.statusCode.toString(),
                    "error" to "retrying with a freshly resolved URL",
                )
                val fresh = PythonBridge.resolve(taskHit(taskId), currentSettings().preferLossless)
                if (!fresh.ok || fresh.downloadUrl.isBlank()) throw error
                url = fresh.downloadUrl
                headers = fresh.headers
            }
        }
        throw lastError ?: IOException("audio download failed")
    }

    private suspend fun streamToPart(
        taskId: Long,
        url: String,
        headers: DownloadHeaders,
        part: File,
        expectedTotal: Long,
    ): Long = withContext(Dispatchers.IO) {
        val initial = ResumePlanner.initial(part.length(), expectedTotal)
        if (initial.treatAsComplete) {
            val size = part.length()
            dao.updateProgress(taskId, size, size, 0L, System.currentTimeMillis())
            return@withContext size
        }
        val request = buildAudioRequest(url, headers, initial.offset)
        okHttp.newCall(request).execute().use { response ->
            val plan = ResumePlanner.onResponse(
                statusCode = response.code,
                requestedOffset = initial.offset,
                knownTotal = expectedTotal,
                partLength = part.length(),
            )
            if (plan is ResumePlanner.ResponsePlan.AlreadyComplete) {
                val size = part.length()
                dao.updateProgress(taskId, size, size, 0L, System.currentTimeMillis())
                return@withContext size
            }
            if (!response.isSuccessful) {
                BilingualLog.w(
                    LogEvent.NETWORK_ERROR,
                    "url" to url,
                    "code" to response.code.toString(),
                    "error" to response.message,
                )
                if (response.code == 416 && part.exists()) {
                    part.delete()
                }
                throw DownloadHttpException(response.code, url, "HTTP ${response.code} ${response.message}")
            }
            var offset = initial.offset
            var append = initial.append
            if (plan is ResumePlanner.ResponsePlan.Append) {
                offset = plan.offset
                append = true
            } else {
                offset = 0L
                append = false
            }
            if (offset > 0L && !part.exists()) {
                offset = 0L
                append = false
            }
            val body = response.body ?: throw IOException("empty response body")
            val contentLength = body.contentLength()
            val total = when {
                expectedTotal > 0L -> expectedTotal
                contentLength > 0L -> offset + contentLength
                else -> 0L
            }
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            val sessionStartMs = System.currentTimeMillis()
            var sessionBytes = 0L
            var downloaded = offset
            var lastDbUpdateMs = 0L
            var lastLogMs = 0L
            FileOutputStream(part, append).use { output ->
                val input = body.byteStream()
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    sessionBytes += read
                    val now = System.currentTimeMillis()
                    if (ProgressMath.shouldEmit(now, lastDbUpdateMs, ProgressMath.DB_UPDATE_INTERVAL_MS)) {
                        lastDbUpdateMs = now
                        val speed = ProgressMath.bytesPerSecond(sessionBytes, now - sessionStartMs)
                        dao.updateProgress(taskId, downloaded, total, speed, now)
                        refreshNotification(force = false)
                    }
                    if (ProgressMath.shouldEmit(now, lastLogMs, ProgressMath.LOG_INTERVAL_MS)) {
                        lastLogMs = now
                        BilingualLog.d(
                            LogEvent.DOWNLOAD_PROGRESS,
                            "taskId" to taskId.toString(),
                            "percent" to (ProgressMath.percent(downloaded, total) ?: 0).toString(),
                            "speed" to ProgressMath.speedKibPerSecond(
                                ProgressMath.bytesPerSecond(sessionBytes, now - sessionStartMs),
                            ).toString(),
                        )
                    }
                }
            }
            val finalSize = part.length()
            dao.updateProgress(
                taskId,
                finalSize,
                if (total > 0L) total else finalSize,
                0L,
                System.currentTimeMillis(),
            )
            // Only the HTTP Content-Length is a hard guarantee; the resolver's
            // size probe is a hint and may be slightly off (or wrong after a
            // re-resolve), so it must not turn a complete file into a failure.
            val requiredSize = if (contentLength > 0L) offset + contentLength else 0L
            if (requiredSize > 0L && finalSize < requiredSize) {
                throw DownloadIncompleteException(finalSize, requiredSize)
            }
            finalSize
        }
    }

    private fun buildAudioRequest(url: String, headers: DownloadHeaders, offset: Long): Request {
        if (url.isBlank()) throw IOException("empty download URL")
        val builder = Request.Builder()
        val builderWithUrl = try {
            builder.url(url)
        } catch (error: IllegalArgumentException) {
            throw IOException("invalid download URL: $url", error)
        }
        builderWithUrl.header("User-Agent", HttpHeaders.userAgent(headers.userAgent))
        builderWithUrl.header("Accept", "*/*")
        if (HttpHeaders.hasValue(headers.referer)) {
            builderWithUrl.header("Referer", HttpHeaders.sanitizeValue(headers.referer))
        }
        if (HttpHeaders.hasValue(headers.cookies)) {
            builderWithUrl.header("Cookie", HttpHeaders.sanitizeValue(headers.cookies))
        }
        if (offset > 0L) {
            builderWithUrl.header(HttpHeaders.RANGE_HEADER, HttpHeaders.rangeValue(offset))
        }
        return builderWithUrl.build()
    }

    // ------------------------------------------------------- cover / lyrics / tags

    private suspend fun downloadCover(
        taskId: Long,
        resolved: ResolvedSong,
        task: DownloadTaskEntity,
    ): File? = withContext(Dispatchers.IO) {
        val url = resolved.coverUrl.ifBlank { task.coverUrl }
        if (url.isBlank()) return@withContext null
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", HttpHeaders.DEFAULT_USER_AGENT)
                .header("Accept", "image/*,*/*;q=0.8")
                .build()
            okHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("empty cover response")
                val contentType = body.contentType()?.toString().orEmpty()
                if (contentType.isNotEmpty() && !contentType.startsWith("image/")) {
                    throw IOException("not an image: $contentType")
                }
                val declaredLength = body.contentLength()
                if (declaredLength > MAX_COVER_BYTES) {
                    throw IOException("cover too large: $declaredLength")
                }
                val file = coverFile(taskId)
                var written = 0L
                file.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(COPY_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read
                            if (written > MAX_COVER_BYTES) {
                                throw IOException("cover too large: $written")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                if (written <= 0L) throw IOException("empty cover body")
                file
            }
        }.onFailure { error ->
            BilingualLog.w(
                LogEvent.COVER_DOWNLOAD_FAILED,
                "title" to task.title,
                "error" to (error.message ?: error.javaClass.simpleName),
            )
        }.getOrNull()
    }

    private suspend fun fetchLyricsIfNeeded(
        task: DownloadTaskEntity,
        resolved: ResolvedSong,
        snapshot: AppSettings,
    ): String {
        if (resolved.lyric.isNotBlank()) {
            BilingualLog.d(
                LogEvent.LYRICS_FOUND,
                "title" to task.title,
                "provider" to resolved.lyricProvider.ifBlank { "resolver" },
                "lines" to resolved.lyric.lines().size.toString(),
            )
            return resolved.lyric
        }
        if (!snapshot.embedLyrics && !snapshot.writeLrc) return ""
        val response = PythonBridge.fetchLyrics(
            LyricsRequest(
                source = task.source,
                sourceId = task.sourceId,
                title = task.title,
                artist = task.artist,
                album = task.album,
                raw = task.sourceRaw,
            ),
        )
        if (response.ok && response.lyrics.isNotBlank()) {
            BilingualLog.i(
                LogEvent.LYRICS_FOUND,
                "title" to task.title,
                "provider" to response.provider.ifBlank { "unknown" },
                "lines" to response.lyrics.lines().size.toString(),
            )
            return response.lyrics
        }
        BilingualLog.w(LogEvent.LYRICS_MISSING, "title" to task.title)
        return ""
    }

    private suspend fun tagAudioFile(
        taskId: Long,
        task: DownloadTaskEntity,
        resolved: ResolvedSong,
        file: File,
        cover: File?,
        lyrics: String,
        snapshot: AppSettings,
    ) {
        if (!PythonBridge.isReady()) {
            BilingualLog.w(
                LogEvent.TAG_FAILED,
                "taskId" to taskId.toString(),
                "error" to "python engine is not ready",
            )
            return
        }
        BilingualLog.d(
            LogEvent.TAG_START,
            "taskId" to taskId.toString(),
            "file" to file.absolutePath,
        )
        val artist = resolved.artist.ifBlank { task.artist }
        val response = PythonBridge.tagAudio(
            TagAudioRequest(
                path = file.absolutePath,
                title = resolved.title.ifBlank { task.title },
                artist = artist,
                album = resolved.album.ifBlank { task.album },
                albumArtist = artist,
                trackNumber = "",
                year = task.year,
                source = task.source,
                comment = "MusicDL",
                coverPath = if (snapshot.embedCover && cover != null) cover.absolutePath else "",
                lyrics = if (snapshot.embedLyrics) lyrics else "",
            ),
        )
        if (response.ok) {
            BilingualLog.d(
                LogEvent.TAG_DONE,
                "taskId" to taskId.toString(),
                "fields" to response.embedded.joinToString(","),
            )
        } else {
            BilingualLog.w(
                LogEvent.TAG_FAILED,
                "taskId" to taskId.toString(),
                "error" to response.message.ifBlank { "tagging failed" },
            )
        }
    }

    // ------------------------------------------------------------- completion

    private suspend fun failTask(taskId: Long, error: BilingualError) = withContext(NonCancellable) {
        val task = dao.task(taskId) ?: return@withContext
        val updated = dao.markFailed(
            id = taskId,
            zh = error.zh,
            en = error.en,
            now = System.currentTimeMillis(),
        )
        if (updated > 0) {
            BilingualLog.e(
                LogEvent.DOWNLOAD_FAILED,
                "taskId" to taskId.toString(),
                "title" to displayTitle(task.title, task.sourceId),
                "error" to error.oneLine,
            )
        }
        partFile(taskId).delete()
        coverFile(taskId).delete()
    }

    private suspend fun handleCancellation(taskId: Long) = withContext(NonCancellable) {
        val task = dao.task(taskId) ?: return@withContext
        when (task.downloadStatus) {
            DownloadStatus.CANCELED -> {
                partFile(taskId).delete()
                coverFile(taskId).delete()
            }
            DownloadStatus.PAUSED -> Unit // Keep the .part file for resume.
            else -> {
                // Unexpected stop (service killed / engine shutdown): keep the
                // partial file so the user can resume where it stopped.
                val updated = dao.markInterrupted(taskId, System.currentTimeMillis())
                if (updated > 0) {
                    BilingualLog.w(
                        LogEvent.DOWNLOAD_INTERRUPTED,
                        "taskId" to taskId.toString(),
                        "reason" to "download engine stopped",
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun insertTask(hit: SearchHit): Long {
        val now = System.currentTimeMillis()
        val entity = DownloadTaskEntity(
            source = hit.source,
            sourceId = hit.sourceId,
            title = hit.title,
            artist = hit.artist,
            album = hit.album,
            coverUrl = hit.coverUrl,
            year = hit.year,
            durationSec = hit.durationSec,
            sourceRaw = hit.raw,
            ext = "",
            qualityLabel = hit.qualityHint,
            downloadUrl = "",
            userAgent = "",
            referer = "",
            cookies = "",
            fileName = "",
            targetDisplayPath = "",
            status = DownloadStatus.QUEUED.name,
            progressBytes = 0L,
            totalBytes = 0L,
            bytesPerSecond = 0L,
            errorZh = "",
            errorEn = "",
            createdAt = now,
            updatedAt = now,
            finishedAt = 0L,
        )
        return dao.insert(entity)
    }

    private suspend fun taskHit(taskId: Long): SearchHit {
        val entity = dao.task(taskId) ?: throw IOException("download task $taskId disappeared")
        return entity.toSearchHit()
    }

    private suspend fun currentSettings(): AppSettings =
        runCatching { settings.snapshot() }.getOrDefault(settingsCache)

    private suspend fun awaitPythonReady(): Boolean {
        if (PythonBridge.isReady()) return true
        val deadline = System.currentTimeMillis() + PYTHON_READY_TIMEOUT_MS
        var triedStart = false
        while (System.currentTimeMillis() < deadline) {
            delay(PYTHON_POLL_MS)
            if (PythonBridge.isReady()) return true
            if (!triedStart) {
                triedStart = true
                runCatching { PythonBridge.ensureStarted(context) }
            }
        }
        return PythonBridge.isReady()
    }

    private suspend fun refreshNotification(force: Boolean) {
        val service = serviceRef ?: return
        val now = System.currentTimeMillis()
        if (!force && !ProgressMath.shouldEmit(now, lastNotificationAtMs, ProgressMath.NOTIFICATION_INTERVAL_MS)) {
            return
        }
        lastNotificationAtMs = now
        val active = runCatching { dao.activeTasks() }.getOrDefault(emptyList())
        if (active.isEmpty()) {
            service.updateNotification(DownloadNotificationState.IDLE)
            return
        }
        val running = active.firstOrNull { it.downloadStatus == DownloadStatus.RUNNING }
        val queued = active.count { it.downloadStatus == DownloadStatus.QUEUED }
        service.updateNotification(
            DownloadNotificationState(
                activeCount = active.size,
                queuedCount = queued,
                percent = ProgressMath.aggregatePercent(active.map { it.progressBytes to it.totalBytes }),
                runningTitle = running?.title,
            ),
        )
    }

    private suspend fun pruneOrphanCacheFiles() {
        val knownIds = runCatching { dao.allIds().toSet() }.getOrElse { return }
        listOf(partDir, coverDir).forEach { directory ->
            directory.listFiles()?.forEach { file ->
                val id = file.name.substringBefore('.').toLongOrNull()
                if (id == null || id !in knownIds) {
                    file.delete()
                }
            }
        }
    }

    private fun partFile(taskId: Long): File = File(partDir, DownloadPaths.partFileName(taskId))

    private fun coverFile(taskId: Long): File = File(coverDir, DownloadPaths.coverFileName(taskId))

    private fun displayTitle(title: String, fallback: String): String =
        title.ifBlank { fallback.ifBlank { "unknown" } }

    private companion object {
        const val PYTHON_READY_TIMEOUT_MS: Long = 10_000L
        const val PYTHON_POLL_MS: Long = 250L
        const val SERVICE_START_RETRY_MS: Long = 500L
        const val MAX_AUDIO_ATTEMPTS: Int = 2
        const val COPY_BUFFER_SIZE: Int = 64 * 1024
        const val MAX_COVER_BYTES: Long = 10L * 1024L * 1024L
        val RETRYABLE_HTTP_CODES: Set<Int> = setOf(401, 403, 404, 410, 416)
    }
}
