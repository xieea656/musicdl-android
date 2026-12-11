package top.xieea.musicdl.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persisted download task. The UI observes this table through Room flows, so a
 * download keeps progressing (and its status survives) while the user browses
 * other pages or the process is restarted.
 *
 * [status] stores the [top.xieea.musicdl.core.model.DownloadStatus] name instead
 * of the enum itself; reading an unknown value degrades to INTERRUPTED instead
 * of crashing the database cursor.
 */
@Entity(
    tableName = "download_tasks",
    indices = [Index(value = ["status"]), Index(value = ["createdAt"])],
)
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    // --- catalogue hit (what the user selected) ---
    val source: String,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val year: String,
    val durationSec: Int,
    val sourceRaw: String,
    // --- resolved song (filled after PythonBridge.resolve) ---
    val ext: String,
    val qualityLabel: String,
    val downloadUrl: String,
    val userAgent: String,
    val referer: String,
    val cookies: String,
    // --- persisted progress / result ---
    val fileName: String,
    val targetDisplayPath: String,
    val status: String,
    val progressBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val errorZh: String,
    val errorEn: String,
    val createdAt: Long,
    val updatedAt: Long,
    val finishedAt: Long,
)
