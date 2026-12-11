package top.xieea.musicdl.ui.common

import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.SourceIds
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure formatting / grouping helpers used by the UI.
 *
 * Kept free of Android and Compose types so they can be unit tested on the JVM
 * (see `UiFormatTest`), which is also what CI runs.
 */
object UiFormat {

    /** "3:45", "1:02:03"; "--:--" when the duration is unknown. */
    fun duration(seconds: Int): String {
        if (seconds <= 0) return "--:--"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
        }
    }

    /** Human readable byte size using binary units: "820 B", "1.5 KB", "12 MB". */
    fun bytes(value: Long): String {
        if (value <= 0L) return "0 B"
        if (value < 1024L) return "$value B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var scaled = value.toDouble()
        var index = -1
        while (scaled >= 1024.0 && index < units.lastIndex) {
            scaled /= 1024.0
            index++
        }
        return if (scaled < 10.0) {
            String.format(Locale.US, "%.1f %s", scaled, units[index])
        } else {
            String.format(Locale.US, "%.0f %s", scaled, units[index])
        }
    }

    fun speed(bytesPerSecond: Long): String = "${bytes(bytesPerSecond)}/s"

    /** 0f..1f, safe for unknown totals. */
    fun fraction(progress: Long, total: Long): Float =
        if (total <= 0L) 0f else (progress.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)

    /** 0..100, safe for unknown totals. */
    fun percent(progress: Long, total: Long): Int =
        if (total <= 0L) 0 else ((progress.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

    /** "2026-12-11 21:30" in the device time zone. */
    fun timestamp(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String = Instant.ofEpochMilli(epochMillis)
        .atZone(zoneId)
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", locale))

    /**
     * Picks the Chinese or English error copy persisted with a download task.
     * Falls back to the other language and finally to an empty string.
     */
    fun localizedError(task: DownloadTask, chinese: Boolean): String {
        val preferred = if (chinese) task.errorZh else task.errorEn
        val fallback = if (chinese) task.errorEn else task.errorZh
        return preferred.ifBlank { fallback }.trim()
    }

    /** Pure selection toggle shared by the search and history-detail screens. */
    fun toggleSelection(current: Set<Int>, index: Int, selected: Boolean): Set<Int> =
        if (selected) current + index else current - index

    /** Order used when mixing search hits from several sources. */
    fun sourceOrder(source: String): Int {
        val index = SourceIds.ALL.indexOf(source)
        return if (index >= 0) index else SourceIds.ALL.size
    }
}

/** Visual groups of the downloads screen (order matters: rendered top to bottom). */
enum class DownloadGroup {
    ACTIVE,
    INTERRUPTED,
    COMPLETED,
    CANCELED,
}

val DOWNLOAD_GROUP_ORDER: List<DownloadGroup> = listOf(
    DownloadGroup.ACTIVE,
    DownloadGroup.INTERRUPTED,
    DownloadGroup.COMPLETED,
    DownloadGroup.CANCELED,
)

fun downloadGroupOf(status: DownloadStatus): DownloadGroup = when (status) {
    DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.PAUSED -> DownloadGroup.ACTIVE
    DownloadStatus.INTERRUPTED, DownloadStatus.FAILED -> DownloadGroup.INTERRUPTED
    DownloadStatus.COMPLETED -> DownloadGroup.COMPLETED
    DownloadStatus.CANCELED -> DownloadGroup.CANCELED
}

/** One rendered section of the downloads list. */
data class DownloadSection(
    val group: DownloadGroup,
    val tasks: List<DownloadTask>,
)

/**
 * Groups tasks by status group, newest first inside each group, and drops empty
 * groups. Pure function so the behaviour is covered by unit tests.
 */
fun buildDownloadSections(tasks: List<DownloadTask>): List<DownloadSection> =
    DOWNLOAD_GROUP_ORDER.mapNotNull { group ->
        val grouped = tasks
            .filter { downloadGroupOf(it.status) == group }
            .sortedByDescending { it.updatedAt }
        if (grouped.isEmpty()) null else DownloadSection(group = group, tasks = grouped)
    }
