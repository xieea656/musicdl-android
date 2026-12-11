package top.xieea.musicdl.download

/** Snapshot the foreground service renders into the ongoing notification. */
data class DownloadNotificationState(
    val activeCount: Int,
    val queuedCount: Int,
    val percent: Int?,
    val runningTitle: String?,
) {
    companion object {
        val IDLE = DownloadNotificationState(
            activeCount = 0,
            queuedCount = 0,
            percent = null,
            runningTitle = null,
        )
    }
}

/**
 * Pure bilingual text builder for the download notification.
 *
 * The notification must be readable regardless of the app language (the log
 * files are bilingual too), so the strings carry both languages explicitly.
 * Kept Android-free for JVM unit tests.
 */
object DownloadNotificationFormatter {

    const val CHANNEL_ID: String = "musicdl_downloads"
    const val NOTIFICATION_ID: Int = 1001

    fun channelName(): String = "MusicDL 下载 / Downloads"

    fun channelDescription(): String = "后台下载进度 / Background download progress"

    fun idleTitle(): String = "MusicDL 下载服务 / Download service"

    fun title(activeCount: Int, runningTitle: String?): String {
        val name = runningTitle?.trim().orEmpty()
        return when {
            activeCount <= 0 -> idleTitle()
            name.isNotEmpty() -> "正在下载：$name / Downloading: $name"
            else -> "正在下载 $activeCount 个任务 / Downloading $activeCount tasks"
        }
    }

    fun progressText(activeCount: Int, percent: Int?, queuedCount: Int = 0): String {
        if (activeCount <= 0) return "空闲 / Idle"
        val percentText = percent?.let { "$it%" } ?: "--%"
        return if (queuedCount > 0) {
            "进行中 $activeCount 个 · $percentText · 排队 $queuedCount 个 / " +
                "$activeCount active · $percentText · $queuedCount queued"
        } else {
            "进行中 $activeCount 个 · $percentText / $activeCount active · $percentText"
        }
    }

    fun completedText(count: Int): String = "已完成 $count 首 / Completed $count songs"

    fun percentText(percent: Int?): String = percent?.let { "$it%" } ?: "--%"
}
