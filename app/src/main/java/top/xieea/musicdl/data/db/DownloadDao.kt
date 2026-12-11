package top.xieea.musicdl.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Download queue and task state access.
 *
 * State transitions are performed with conditional UPDATE statements
 * (`WHERE status = ...`) so the database remains the single source of truth and
 * two racing actors (UI actions vs. the engine) can never move a task into an
 * impossible state.
 */
@Dao
interface DownloadDao {

    @Insert
    suspend fun insert(task: DownloadTaskEntity): Long

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC, id DESC")
    fun tasksFlow(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN ('QUEUED', 'RUNNING')")
    fun activeCountFlow(): Flow<Int>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun task(id: Long): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status = 'QUEUED' ORDER BY createdAt ASC, id ASC LIMIT 1")
    suspend fun nextQueued(): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'RUNNING') ORDER BY createdAt ASC, id ASC")
    suspend fun activeTasks(): List<DownloadTaskEntity>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun activeCount(): Int

    @Query("SELECT id FROM download_tasks")
    suspend fun allIds(): List<Long>

    /** QUEUED -> RUNNING, the only transition the scheduler performs. */
    @Query(
        "UPDATE download_tasks SET status = 'RUNNING', updatedAt = :now " +
            "WHERE id = :id AND status = 'QUEUED'",
    )
    suspend fun claimQueued(id: Long, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = 'PAUSED', bytesPerSecond = 0, updatedAt = :now " +
            "WHERE id = :id AND status IN ('QUEUED', 'RUNNING')",
    )
    suspend fun markPaused(id: Long, now: Long): Int

    /** Keeps the downloaded part file, so resume continues where it stopped. */
    @Query(
        "UPDATE download_tasks SET status = 'QUEUED', errorZh = '', errorEn = '', finishedAt = 0, " +
            "updatedAt = :now WHERE id = :id AND status IN ('PAUSED', 'INTERRUPTED')",
    )
    suspend fun requeue(id: Long, now: Long): Int

    /** Restarts the download from zero (fresh resolve + fresh part file). */
    @Query(
        "UPDATE download_tasks SET status = 'QUEUED', progressBytes = 0, totalBytes = 0, " +
            "bytesPerSecond = 0, errorZh = '', errorEn = '', fileName = '', " +
            "targetDisplayPath = '', finishedAt = 0, updatedAt = :now " +
            "WHERE id = :id AND status IN ('FAILED', 'CANCELED', 'INTERRUPTED')",
    )
    suspend fun resetForRetry(id: Long, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = 'CANCELED', bytesPerSecond = 0, " +
            "updatedAt = :now, finishedAt = :now " +
            "WHERE id = :id AND status NOT IN ('COMPLETED', 'CANCELED')",
    )
    suspend fun markCanceled(id: Long, now: Long): Int

    @Query(
        "UPDATE download_tasks SET progressBytes = :progress, totalBytes = :total, " +
            "bytesPerSecond = :speed, updatedAt = :now " +
            "WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun updateProgress(id: Long, progress: Long, total: Long, speed: Long, now: Long)

    @Query(
        "UPDATE download_tasks SET ext = :ext, qualityLabel = :quality, downloadUrl = :url, " +
            "userAgent = :userAgent, referer = :referer, cookies = :cookies, " +
            "totalBytes = :totalBytes, " +
            "coverUrl = CASE WHEN coverUrl = '' THEN :coverUrl ELSE coverUrl END, " +
            "updatedAt = :now WHERE id = :id",
    )
    suspend fun updateResolved(
        id: Long,
        ext: String,
        quality: String,
        url: String,
        userAgent: String,
        referer: String,
        cookies: String,
        totalBytes: Long,
        coverUrl: String,
        now: Long,
    )

    @Query(
        "UPDATE download_tasks SET status = 'COMPLETED', progressBytes = :size, " +
            "totalBytes = :size, bytesPerSecond = 0, fileName = :fileName, " +
            "targetDisplayPath = :targetPath, errorZh = '', errorEn = '', " +
            "updatedAt = :now, finishedAt = :now WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun markCompleted(id: Long, size: Long, fileName: String, targetPath: String, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = 'FAILED', errorZh = :zh, errorEn = :en, " +
            "bytesPerSecond = 0, updatedAt = :now WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun markFailed(id: Long, zh: String, en: String, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = 'INTERRUPTED', bytesPerSecond = 0, updatedAt = :now " +
            "WHERE id = :id AND status = 'RUNNING'",
    )
    suspend fun markInterrupted(id: Long, now: Long): Int

    @Query(
        "UPDATE download_tasks SET status = 'INTERRUPTED', bytesPerSecond = 0, updatedAt = :now " +
            "WHERE status = 'RUNNING'",
    )
    suspend fun markAllInterrupted(now: Long): Int

    @Query("DELETE FROM download_tasks WHERE status IN ('COMPLETED', 'CANCELED')")
    suspend fun deleteFinished(): Int
}
