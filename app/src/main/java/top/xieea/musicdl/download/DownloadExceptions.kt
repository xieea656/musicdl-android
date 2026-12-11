package top.xieea.musicdl.download

import java.io.IOException

/** Non-2xx HTTP response while streaming an audio/cover file. */
class DownloadHttpException(
    val statusCode: Int,
    val url: String,
    message: String,
) : IOException(message)

/**
 * The server closed the connection before the expected number of bytes arrived.
 * The partial file is kept so the user can resume/retry.
 */
class DownloadIncompleteException(
    val downloaded: Long,
    val expected: Long,
) : IOException("download incomplete: $downloaded/$expected bytes")
