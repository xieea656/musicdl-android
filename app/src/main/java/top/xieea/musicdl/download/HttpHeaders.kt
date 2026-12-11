package top.xieea.musicdl.download

/**
 * HTTP header helpers for the streaming download.
 *
 * OkHttp rejects header values containing CR/LF; resolved songs come from
 * third-party APIs, so every value is sanitised before being sent.
 */
object HttpHeaders {

    const val DEFAULT_USER_AGENT: String =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    const val RANGE_HEADER: String = "Range"

    /** Removes CR/LF/other control characters that would make OkHttp throw. */
    fun sanitizeValue(value: String): String {
        if (value.isEmpty()) return ""
        val builder = StringBuilder(value.length)
        value.forEach { character ->
            builder.append(if (character == '\r' || character == '\n' || character.code < 0x20) ' ' else character)
        }
        return builder.toString().trim()
    }

    fun hasValue(value: String): Boolean = sanitizeValue(value).isNotEmpty()

    fun userAgent(requested: String): String =
        sanitizeValue(requested).ifEmpty { DEFAULT_USER_AGENT }

    fun rangeValue(offset: Long): String = "bytes=$offset-"
}
