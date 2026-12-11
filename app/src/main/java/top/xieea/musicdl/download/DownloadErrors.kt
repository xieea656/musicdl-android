package top.xieea.musicdl.download

import top.xieea.musicdl.storage.TargetStoreException
import java.io.IOException

/**
 * A Chinese/English message pair for a failed download. Both halves always get
 * persisted on the task (`errorZh` / `errorEn`) and written to the bilingual log.
 */
data class BilingualError(
    val zh: String,
    val en: String,
) {
    /** Single line used by the log files (`{reason}` style templates). */
    val oneLine: String get() = "$zh / $en"
}

/** Maps low-level failures to bilingual, user-readable download errors. */
object DownloadErrors {

    fun pythonNotReady(): BilingualError = BilingualError(
        zh = "Python 引擎尚未就绪，无法解析下载地址，请稍后重试",
        en = "The Python engine is not ready, so the download URL cannot be resolved yet; retry later",
    )

    fun serviceUnavailable(): BilingualError = BilingualError(
        zh = "下载服务未能启动，请保持应用在前台后重试",
        en = "The download service could not start; keep the app in the foreground and retry",
    )

    fun resolveFailed(detail: String): BilingualError = BilingualError(
        zh = "解析下载地址失败：${detail.ifBlank { "未知原因" }}",
        en = "Failed to resolve the download URL: ${detail.ifBlank { "unknown reason" }}",
    )

    fun networkError(url: String, statusCode: Int, detail: String): BilingualError {
        val safeUrl = url.ifBlank { "unknown URL" }
        val safeDetail = detail.trim()
        return BilingualError(
            zh = if (safeDetail.isEmpty()) {
                "网络错误（HTTP $statusCode）：$safeUrl"
            } else {
                "网络错误（HTTP $statusCode）：$safeUrl $safeDetail"
            },
            en = if (safeDetail.isEmpty()) {
                "Network error (HTTP $statusCode) for $safeUrl"
            } else {
                "Network error (HTTP $statusCode) for $safeUrl: $safeDetail"
            },
        )
    }

    fun incomplete(downloaded: Long, expected: Long): BilingualError = BilingualError(
        zh = "下载不完整：已下载 $downloaded / $expected 字节，可重试续传",
        en = "Download incomplete: $downloaded of $expected bytes; retry to resume",
    )

    fun storage(zh: String, en: String): BilingualError = BilingualError(zh = zh, en = en)

    fun unknown(detail: String): BilingualError = BilingualError(
        zh = "下载失败：${detail.ifBlank { "未知错误" }}",
        en = "Download failed: ${detail.ifBlank { "unknown error" }}",
    )

    fun fromThrowable(error: Throwable): BilingualError = when (error) {
        is TargetStoreException -> BilingualError(zh = error.zh, en = error.en)
        is DownloadHttpException -> networkError(
            url = error.url,
            statusCode = error.statusCode,
            detail = error.message.orEmpty(),
        )
        is DownloadIncompleteException -> incomplete(error.downloaded, error.expected)
        is IOException -> BilingualError(
            zh = "网络或存储错误：${error.message ?: error.javaClass.simpleName}",
            en = "Network or storage error: ${error.message ?: error.javaClass.simpleName}",
        )
        else -> unknown(error.message ?: error.javaClass.simpleName)
    }
}
