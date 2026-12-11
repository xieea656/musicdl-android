package top.xieea.musicdl.ui.common

import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.SourceIds

/**
 * Compose-free mappings from domain values to string resources.
 *
 * Living in a separate file keeps them usable from JVM unit tests without
 * pulling in any composable.
 */
fun sourceNameRes(source: String): Int = when (source) {
    SourceIds.KUWO -> R.string.source_kuwo
    SourceIds.KUGOU -> R.string.source_kugou
    SourceIds.NETEASE -> R.string.source_netease
    SourceIds.QIANQIAN -> R.string.source_qianqian
    SourceIds.MIGU -> R.string.source_migu
    SourceIds.QQ -> R.string.source_qq
    else -> R.string.source_other
}

fun statusLabelRes(status: DownloadStatus): Int = when (status) {
    DownloadStatus.QUEUED -> R.string.downloads_status_queued
    DownloadStatus.RUNNING -> R.string.downloads_status_running
    DownloadStatus.PAUSED -> R.string.downloads_status_paused
    DownloadStatus.COMPLETED -> R.string.downloads_status_completed
    DownloadStatus.INTERRUPTED -> R.string.downloads_status_interrupted
    DownloadStatus.FAILED -> R.string.downloads_status_failed
    DownloadStatus.CANCELED -> R.string.downloads_status_canceled
}

fun downloadGroupLabelRes(group: DownloadGroup): Int = when (group) {
    DownloadGroup.ACTIVE -> R.string.downloads_status_running
    DownloadGroup.INTERRUPTED -> R.string.downloads_status_interrupted
    DownloadGroup.COMPLETED -> R.string.downloads_status_completed
    DownloadGroup.CANCELED -> R.string.downloads_status_canceled
}
