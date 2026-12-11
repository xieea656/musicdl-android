package top.xieea.musicdl.storage

/** Audio MIME type mapping used when publishing files to MediaStore / SAF. */
object MimeTypes {

    const val FALLBACK: String = "application/octet-stream"
    const val TEXT_PLAIN: String = "text/plain"

    private val BY_EXTENSION: Map<String, String> = mapOf(
        "mp3" to "audio/mpeg",
        "flac" to "audio/flac",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "opus" to "audio/opus",
        "wav" to "audio/wav",
        "ape" to "audio/x-ape",
        "wma" to "audio/x-ms-wma",
        "mp4" to "audio/mp4",
        "m4b" to "audio/mp4",
    )

    fun forExtension(extension: String): String {
        val key = extension.trim().lowercase().removePrefix(".")
        return BY_EXTENSION[key] ?: FALLBACK
    }

    fun isAudio(mimeType: String): Boolean = mimeType.startsWith("audio/")
}
