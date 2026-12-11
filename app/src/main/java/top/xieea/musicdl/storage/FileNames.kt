package top.xieea.musicdl.storage

/**
 * Pure file-name helpers for the flat storage layout (`Download/Music/artist - title.ext`).
 *
 * Deliberately free of Android imports so it can be covered by JVM unit tests.
 * The Android target stores (MediaStore / legacy files / SAF) all use the same
 * sanitising and collision-numbering rules, so a file that already exists is
 * never overwritten; instead `" (2)"`, `" (3)"`, ... is appended before the
 * extension.
 */
object FileNames {

    /** Maximum length of the base name (without extension), measured in UTF-8 bytes. */
    const val MAX_BASE_BYTES: Int = 180

    const val FALLBACK_ARTIST: String = "Unknown artist"
    const val FALLBACK_TITLE: String = "Unknown title"
    const val DEFAULT_EXTENSION: String = "mp3"

    private const val MAX_ATTEMPTS: Int = 200

    /** Characters that are illegal on FAT/exFAT/sdcardfs and most DocumentProviders. */
    private val ILLEGAL_CHARS = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    private val WHITESPACE = Regex("\\s+")
    private val CONTROL_CHARS = Regex("[\\p{Cntrl}]")

    /**
     * Makes [raw] safe to use as the base of a file name:
     * newlines/control characters become spaces, illegal characters are dropped,
     * runs of whitespace collapse, leading/trailing dots and spaces are removed
     * and the result is truncated to [maxBytes] UTF-8 bytes without splitting a
     * surrogate pair.
     *
     * Returns an empty string when nothing usable remains.
     */
    fun sanitize(raw: String, maxBytes: Int = MAX_BASE_BYTES): String {
        if (raw.isEmpty()) return ""
        var text = raw.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ')
        text = CONTROL_CHARS.replace(text, " ")
        for (illegal in ILLEGAL_CHARS) {
            text = text.replace(illegal, ' ')
        }
        text = WHITESPACE.replace(text, " ").trim()
        text = trimDotsAndSpaces(text)
        text = trimToUtf8Bytes(text, maxBytes)
        return trimDotsAndSpaces(text)
    }

    /** Like [sanitize] but falls back to [fallback] (then to `"Unknown"`) when empty. */
    fun sanitizeOr(raw: String, fallback: String): String {
        val clean = sanitize(raw)
        if (clean.isNotEmpty()) return clean
        val fallbackClean = sanitize(fallback)
        return fallbackClean.ifEmpty { "Unknown" }
    }

    /** `artist - title.ext`, both parts sanitised, extension normalised. */
    fun audioDisplayName(artist: String, title: String, ext: String): String {
        val safeArtist = sanitizeOr(artist, FALLBACK_ARTIST)
        val safeTitle = sanitizeOr(title, FALLBACK_TITLE)
        return withExtension("$safeArtist - $safeTitle", ext)
    }

    /** Lower-case, dot-less, alphanumeric extension; falls back to `mp3`. */
    fun normalizeExtension(ext: String): String {
        val cleaned = ext.trim().lowercase().removePrefix(".").filter { it.isLetterOrDigit() }
        return cleaned.ifEmpty { DEFAULT_EXTENSION }
    }

    fun withExtension(base: String, ext: String): String {
        val trimmedBase = trimDotsAndSpaces(base)
        val safeBase = trimmedBase.ifEmpty { FALLBACK_TITLE }
        return "$safeBase.${normalizeExtension(ext)}"
    }

    /** Splits `"name.ext"` into base and extension; extension is empty when absent. */
    fun splitExtension(displayName: String): Pair<String, String> {
        val dot = displayName.lastIndexOf('.')
        return if (dot <= 0) {
            displayName to ""
        } else {
            displayName.substring(0, dot) to displayName.substring(dot + 1)
        }
    }

    /** `"A - B.mp3"` + 2 => `"A - B (2).mp3"`; index <= 1 returns the name unchanged. */
    fun numbered(displayName: String, index: Int): String {
        if (index <= 1) return displayName
        val (base, ext) = splitExtension(displayName)
        return if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
    }

    /** `"A - B (2).mp3"` => `"A - B (2).lrc"`. */
    fun lrcNameFor(audioDisplayName: String): String = "${splitExtension(audioDisplayName).first}.lrc"

    /** Picks the first free name: the desired one, then `" (2)"`, `" (3)"`, ... */
    fun unique(desired: String, exists: (String) -> Boolean): String {
        if (!exists(desired)) return desired
        var index = 2
        while (index <= MAX_ATTEMPTS) {
            val candidate = numbered(desired, index)
            if (!exists(candidate)) return candidate
            index++
        }
        val marker = (System.currentTimeMillis() % 100_000L).toInt().coerceAtLeast(1)
        return numbered(desired, marker)
    }

    /** Last path segment of a display path (`Download/Music/x.mp3` -> `x.mp3`). */
    fun displayNameFromPath(path: String): String =
        path.substringAfterLast('/').substringAfterLast('\\')

    /** Truncates [text] to at most [maxBytes] UTF-8 bytes on a code point boundary. */
    fun trimToUtf8Bytes(text: String, maxBytes: Int): String {
        if (maxBytes <= 0 || text.isEmpty()) return ""
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val size = utf8Size(codePoint)
            if (bytes + size > maxBytes) break
            bytes += size
            index += Character.charCount(codePoint)
        }
        return text.substring(0, index)
    }

    private fun trimDotsAndSpaces(value: String): String = value.trim().trim('.', ' ')

    private fun utf8Size(codePoint: Int): Int = when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }
}
