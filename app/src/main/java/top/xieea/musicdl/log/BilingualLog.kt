package top.xieea.musicdl.log

import android.content.Context
import android.util.Log
import top.xieea.musicdl.core.model.LogLevel
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Bilingual file logger.
 *
 * Requirement: keep an English copy and a Chinese copy of the log on disk so the
 * user and the developer can collaborate without translation round-trips.
 *
 * Files (per local day):
 *  - `<external files dir>/logs/musicdl-en-YYYY-MM-DD.log`
 *  - `<external files dir>/logs/musicdl-zh-YYYY-MM-DD.log`
 *
 * On most devices the external-files directory resolves to
 * `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/`.
 * If external storage is unavailable the logger falls back to
 * `/data/data/top.xieea.musicdl/files/logs/`.
 *
 * The exact paths are exposed through [englishLogPath], [chineseLogPath] and
 * [logsDirectory] and are rendered on the Settings screen.
 */
object BilingualLog {

    private const val TAG = "MusicDL"
    private const val MAX_FILE_BYTES = 8L * 1024L * 1024L

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private val levelRef = AtomicReference(LogLevel.INFO)
    private lateinit var dirEn: File
    private lateinit var dirZh: File

    private var writerEn: FileWriter? = null
    private var writerZh: FileWriter? = null
    private var dayEn: String = ""
    private var dayZh: String = ""

    fun init(context: Context) {
        synchronized(lock) {
            val base = context.getExternalFilesDir("logs")
                ?: File(context.filesDir, "logs")
            if (!base.exists()) base.mkdirs()
            dirEn = base
            dirZh = base
        }
    }

    fun setLevel(level: LogLevel) {
        levelRef.set(level)
    }

    fun currentLevel(): LogLevel = levelRef.get()

    fun logsDirectory(): File = dirEn

    fun englishLogPath(): String = File(dirEn, "musicdl-en-${dayFormat.format(Date())}.log").absolutePath

    fun chineseLogPath(): String = File(dirZh, "musicdl-zh-${dayFormat.format(Date())}.log").absolutePath

    /** All log files currently on disk, newest first (used by "Export logs"). */
    fun listLogFiles(): List<File> =
        (dirEn.listFiles()?.filter { it.isFile && it.name.endsWith(".log") } ?: emptyList())
            .sortedByDescending { it.lastModified() }

    fun d(event: LogEvent, vararg params: Pair<String, String>) =
        log(LogLevel.DEBUG, event, null, params)

    fun i(event: LogEvent, vararg params: Pair<String, String>) =
        log(LogLevel.INFO, event, null, params)

    fun w(event: LogEvent, vararg params: Pair<String, String>) =
        log(LogLevel.WARN, event, null, params)

    fun e(event: LogEvent, vararg params: Pair<String, String>) =
        log(LogLevel.ERROR, event, null, params)

    fun exception(event: LogEvent, throwable: Throwable, vararg params: Pair<String, String>) =
        log(LogLevel.ERROR, event, throwable, params)

    private fun log(
        level: LogLevel,
        event: LogEvent,
        throwable: Throwable?,
        params: Array<out Pair<String, String>>,
    ) {
        val effective = maxOf(level, event.baseLevel)
        if (effective < levelRef.get()) return

        val timestamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        val values = params.toMap()
        val en = render(event.en, values)
        val zh = render(event.zh, values)
        val suffixEn = throwable?.let { " stack=${it.stackTraceToString().replace('\n', ' ')}" } ?: ""
        val suffixZh = throwable?.let { " 堆栈=${it.stackTraceToString().replace('\n', ' ')}" } ?: ""

        val lineEn = "$timestamp ${level.enLabel.padEnd(5)} ${event.id} $en$suffixEn"
        val lineZh = "$timestamp ${level.zhLabel.padEnd(5)} ${event.id} $zh$suffixZh"

        Log.println(level.logcatPriority, TAG, "$lineEn")
        synchronized(lock) {
            if (::dirEn.isInitialized) {
                append(dirEn, lineEn, english = true)
                append(dirZh, lineZh, english = false)
            }
        }
    }

    private fun append(dir: File, line: String, english: Boolean) {
        try {
            val today = synchronized(dayFormat) { dayFormat.format(Date()) }
            if (english) {
                if (writerEn == null || dayEn != today) {
                    writerEn?.flushQuietly()
                    writerEn = FileWriter(logFile(dir, today, english), true)
                    dayEn = today
                }
                writerEn?.apply { write(line); write("\n"); flush() }
            } else {
                if (writerZh == null || dayZh != today) {
                    writerZh?.flushQuietly()
                    writerZh = FileWriter(logFile(dir, today, english), true)
                    dayZh = today
                }
                writerZh?.apply { write(line); write("\n"); flush() }
            }
            rotateIfNeeded(logFile(dir, today, english))
        } catch (io: IOException) {
            Log.w(TAG, "log write failed: ${io.message}")
        }
    }

    private fun logFile(dir: File, day: String, english: Boolean): File =
        File(dir, "musicdl-${if (english) "en" else "zh"}-$day.log")

    private fun rotateIfNeeded(file: File) {
        if (file.length() <= MAX_FILE_BYTES) return
        val rotated = File(file.parentFile, file.nameWithoutExtension + ".1.log")
        if (rotated.exists()) rotated.delete()
        file.renameTo(rotated)
        if (writerEn != null && file.name.contains("-en-")) { writerEn?.close(); writerEn = null }
        if (writerZh != null && file.name.contains("-zh-")) { writerZh?.close(); writerZh = null }
    }

    private fun render(template: String, values: Map<String, String>): String {
        var result = template
        for ((key, value) in values) {
            result = result.replace("{$key}", sanitize(value))
        }
        return result.replace('\n', ' ')
    }

    private fun sanitize(value: String): String =
        value.replace('\n', ' ').replace('\r', ' ').take(600)

    private fun FileWriter.flushQuietly() {
        runCatching { flush() }
        runCatching { close() }
    }

    private val LogLevel.enLabel: String
        get() = when (this) {
            LogLevel.ERROR -> "ERROR"
            LogLevel.WARN -> "WARN"
            LogLevel.INFO -> "INFO"
            LogLevel.DEBUG -> "DEBUG"
        }

    private val LogLevel.zhLabel: String
        get() = when (this) {
            LogLevel.ERROR -> "错误"
            LogLevel.WARN -> "警告"
            LogLevel.INFO -> "信息"
            LogLevel.DEBUG -> "调试"
        }

    private val LogLevel.logcatPriority: Int
        get() = when (this) {
            LogLevel.ERROR -> Log.ERROR
            LogLevel.WARN -> Log.WARN
            LogLevel.INFO -> Log.INFO
            LogLevel.DEBUG -> Log.DEBUG
        }
}
