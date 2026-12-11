package top.xieea.musicdl.download

import top.xieea.musicdl.core.model.DownloadStatus

/**
 * The only legal download status transitions. The engine performs them with
 * conditional SQL updates, so this object is the shared specification used by
 * the engine and by the JVM unit tests.
 */
object DownloadStateMachine {

    fun validTransitions(from: DownloadStatus): Set<DownloadStatus> = when (from) {
        DownloadStatus.QUEUED -> setOf(
            DownloadStatus.RUNNING,
            DownloadStatus.PAUSED,
            DownloadStatus.CANCELED,
        )
        DownloadStatus.RUNNING -> setOf(
            DownloadStatus.PAUSED,
            DownloadStatus.COMPLETED,
            DownloadStatus.FAILED,
            DownloadStatus.INTERRUPTED,
            DownloadStatus.CANCELED,
        )
        DownloadStatus.PAUSED -> setOf(DownloadStatus.QUEUED, DownloadStatus.CANCELED)
        DownloadStatus.INTERRUPTED -> setOf(DownloadStatus.QUEUED, DownloadStatus.CANCELED)
        DownloadStatus.FAILED -> setOf(DownloadStatus.QUEUED, DownloadStatus.CANCELED)
        DownloadStatus.COMPLETED -> emptySet()
        DownloadStatus.CANCELED -> emptySet()
    }

    fun canTransition(from: DownloadStatus, to: DownloadStatus): Boolean = to in validTransitions(from)

    /** Pause is only meaningful while the task is queued or streaming. */
    fun canPause(status: DownloadStatus): Boolean = canTransition(status, DownloadStatus.PAUSED)

    /** Resume continues a paused/interrupted task with its existing `.part` file. */
    fun canResume(status: DownloadStatus): Boolean =
        status == DownloadStatus.PAUSED || status == DownloadStatus.INTERRUPTED

    /** Retry restarts a failed/canceled/interrupted task from zero. */
    fun canRetry(status: DownloadStatus): Boolean =
        status == DownloadStatus.FAILED ||
            status == DownloadStatus.CANCELED ||
            status == DownloadStatus.INTERRUPTED

    fun canCancel(status: DownloadStatus): Boolean = canTransition(status, DownloadStatus.CANCELED)

    /** Completed/canceled rows may be removed by "clear finished". */
    fun isClearable(status: DownloadStatus): Boolean = status.isTerminal
}
