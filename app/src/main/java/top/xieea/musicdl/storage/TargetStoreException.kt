package top.xieea.musicdl.storage

import java.io.IOException

/**
 * Failure raised by [DefaultTargetStore]. Carries a ready-to-display Chinese and
 * English message so the download engine can persist a bilingual error on the
 * broken task without translating anything on the UI thread.
 */
class TargetStoreException(
    val zh: String,
    val en: String,
    cause: Throwable? = null,
) : IOException(zh, cause)
