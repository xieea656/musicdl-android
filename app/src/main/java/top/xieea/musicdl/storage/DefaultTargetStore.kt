package top.xieea.musicdl.storage

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.xieea.musicdl.core.contracts.TargetStoreApi
import top.xieea.musicdl.core.model.TargetMode
import top.xieea.musicdl.data.TargetConfig
import top.xieea.musicdl.data.settings.TargetModes
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * Writes finished audio files (and `.lrc` sidecars / exported logs) into a
 * location the user can see with a file manager.
 *
 * Modes:
 *  - `MEDIASTORE_DOWNLOAD_MUSIC` (Android 10+): MediaStore Downloads collection,
 *    `RELATIVE_PATH = Download/Music`, written with `IS_PENDING` so other apps
 *    never observe a half-written file.
 *  - `LEGACY_PUBLIC` (Android 8-9): public `Download/Music`, guarded by
 *    `WRITE_EXTERNAL_STORAGE`.
 *  - `SAF_TREE`: a folder chosen by the user through the Storage Access
 *    Framework; its persisted permission is re-taken defensively.
 *
 * All writes share the same flat naming rule: sanitised
 * `artist - title.ext`, collision-suffixed with `" (2)"`, `" (3)"`, ... so an
 * existing file is never overwritten.
 */
class DefaultTargetStore(
    private val context: Context,
    private val config: TargetConfig,
) : TargetStoreApi {

    private val resolver get() = context.contentResolver

    /**
     * Serialises name resolution + file creation: two concurrent downloads of
     * the same song must not both observe `"x.mp3"` as free and create
     * duplicates. The lock is held for the copy as well, which also keeps
     * MediaStore IS_PENDING windows short and ordered.
     */
    private val writeMutex = Mutex()

    override fun currentDisplayPath(): String {
        val snapshot = config.snapshot()
        val mode = TargetModes.effectiveForSdk(snapshot.mode, Build.VERSION.SDK_INT)
        return if (mode == TargetMode.SAF_TREE && snapshot.displayPath.isNotBlank()) {
            snapshot.displayPath
        } else {
            defaultDisplayPath()
        }
    }

    override fun defaultDisplayPath(): String = TargetPaths.DEFAULT_DISPLAY_PATH

    override suspend fun writeFile(source: File, displayName: String, mimeType: String): Result<String> =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                try {
                    Result.success(writeFileInternal(source, displayName, mimeType))
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Result.failure(translate(error))
                }
            }
        }

    override suspend fun writeTextFile(displayName: String, content: String): Result<String> =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                try {
                    Result.success(writeTextInternal(displayName, content))
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Result.failure(translate(error))
                }
            }
        }

    override suspend fun exportLogs(files: List<File>): Result<String> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            try {
                val existing = files
                    .filter { it.isFile && it.length() > 0L }
                    .distinctBy { it.absolutePath }
                if (existing.isEmpty()) {
                    throw TargetStoreException(
                        zh = "没有可导出的日志文件",
                        en = "There are no log files to export",
                    )
                }
                val displayPath = TargetPaths.LOGS_DISPLAY_PATH
                existing.forEach { logFile ->
                    val name = sanitizeName(logFile.name)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        mediaStoreWrite(
                            relativePath = TargetPaths.LOGS_RELATIVE_PATH,
                            displayPath = displayPath,
                            displayName = name,
                            mimeType = MimeTypes.TEXT_PLAIN,
                        ) { output ->
                            logFile.inputStream().use { input -> input.copyTo(output, COPY_BUFFER_SIZE) }
                        }
                    } else {
                        legacyWrite(legacyLogsDir(), displayPath, name) { output ->
                            logFile.inputStream().use { input -> input.copyTo(output, COPY_BUFFER_SIZE) }
                        }
                    }
                }
                BilingualLog.i(
                    LogEvent.LOG_EXPORTED,
                    "dir" to displayPath,
                    "count" to existing.size.toString(),
                )
                Result.success(displayPath)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Result.failure(translate(error))
            }
        }
    }

    override suspend fun exists(displayName: String): Boolean = withContext(Dispatchers.IO) {
        val name = sanitizeName(displayName)
        val snapshot = config.snapshot()
        val mode = TargetModes.effectiveForSdk(snapshot.mode, Build.VERSION.SDK_INT)
        try {
            when (mode) {
                TargetMode.SAF_TREE -> safExists(snapshot.treeUri, name)
                TargetMode.LEGACY_PUBLIC -> File(legacyMusicDir(), name).exists()
                TargetMode.MEDIASTORE_DOWNLOAD_MUSIC -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mediaStoreExists(TargetPaths.DOWNLOADS_RELATIVE_PATH, name)
                } else {
                    File(legacyMusicDir(), name).exists()
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            false
        }
    }

    // ---------------------------------------------------------------- writes

    private fun writeFileInternal(source: File, displayName: String, mimeType: String): String {
        if (!source.isFile || source.length() <= 0L) {
            throw TargetStoreException(
                zh = "下载文件为空，无法保存",
                en = "The downloaded file is empty and cannot be saved",
            )
        }
        val name = sanitizeName(displayName)
        val snapshot = config.snapshot()
        val mode = TargetModes.effectiveForSdk(snapshot.mode, Build.VERSION.SDK_INT)
        val copy: (OutputStream) -> Unit = { output ->
            source.inputStream().use { input -> input.copyTo(output, COPY_BUFFER_SIZE) }
        }
        return when (mode) {
            TargetMode.SAF_TREE -> safWrite(snapshot.treeUri, currentDisplayPath(), name, mimeType, copy)
            TargetMode.LEGACY_PUBLIC -> legacyWrite(legacyMusicDir(), TargetPaths.DEFAULT_DISPLAY_PATH, name, copy)
            TargetMode.MEDIASTORE_DOWNLOAD_MUSIC -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mediaStoreWrite(
                    relativePath = TargetPaths.DOWNLOADS_RELATIVE_PATH,
                    displayPath = TargetPaths.DEFAULT_DISPLAY_PATH,
                    displayName = name,
                    mimeType = mimeType,
                    write = copy,
                )
            } else {
                legacyWrite(legacyMusicDir(), TargetPaths.DEFAULT_DISPLAY_PATH, name, copy)
            }
        }
    }

    private fun writeTextInternal(displayName: String, content: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) {
            throw TargetStoreException(
                zh = "歌词内容为空，无法保存",
                en = "The text content is empty and cannot be saved",
            )
        }
        val name = sanitizeName(displayName)
        val snapshot = config.snapshot()
        val mode = TargetModes.effectiveForSdk(snapshot.mode, Build.VERSION.SDK_INT)
        val writeBytes: (OutputStream) -> Unit = { output -> output.write(bytes) }
        return when (mode) {
            TargetMode.SAF_TREE -> safWrite(snapshot.treeUri, currentDisplayPath(), name, MimeTypes.TEXT_PLAIN, writeBytes)
            TargetMode.LEGACY_PUBLIC -> legacyWrite(legacyMusicDir(), TargetPaths.DEFAULT_DISPLAY_PATH, name, writeBytes)
            TargetMode.MEDIASTORE_DOWNLOAD_MUSIC -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mediaStoreWrite(
                    relativePath = TargetPaths.DOWNLOADS_RELATIVE_PATH,
                    displayPath = TargetPaths.DEFAULT_DISPLAY_PATH,
                    displayName = name,
                    mimeType = MimeTypes.TEXT_PLAIN,
                    write = writeBytes,
                )
            } else {
                legacyWrite(legacyMusicDir(), TargetPaths.DEFAULT_DISPLAY_PATH, name, writeBytes)
            }
        }
    }

    private fun sanitizeName(displayName: String): String {
        val requested = displayName.trim()
        if (requested.isEmpty()) {
            return FileNames.withExtension(FileNames.FALLBACK_TITLE, FileNames.DEFAULT_EXTENSION)
        }
        val (base, extension) = FileNames.splitExtension(requested)
        val safeBase = FileNames.sanitize(base).ifEmpty { FileNames.FALLBACK_TITLE }
        return if (extension.isBlank()) safeBase else FileNames.withExtension(safeBase, extension)
    }

    // ------------------------------------------------------------- MediaStore

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreExists(relativePath: String, displayName: String): Boolean {
        val folder = relativePath.trimEnd('/')
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?) AND " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val args = arrayOf(folder, "$folder/", displayName)
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            return cursor.count > 0
        }
        return false
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreWrite(
        relativePath: String,
        displayPath: String,
        displayName: String,
        mimeType: String,
        write: (OutputStream) -> Unit,
    ): String {
        val folder = relativePath.trimEnd('/') + "/"
        val finalName = FileNames.unique(displayName) { candidate ->
            mediaStoreExists(folder, candidate)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw TargetStoreException(
                zh = "无法在系统媒体库中创建文件：$finalName",
                en = "Could not create a file in the system media store: $finalName",
            )
        try {
            val output = resolver.openOutputStream(uri)
                ?: throw TargetStoreException(
                    zh = "无法打开系统媒体库文件写入：$finalName",
                    en = "Could not open the media store file for writing: $finalName",
                )
            output.use { stream -> write(stream) }
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        return "$displayPath/$finalName"
    }

    // ---------------------------------------------------------------- legacy

    @Suppress("DEPRECATION")
    private fun legacyMusicDir(): File {
        ensureLegacyPermission()
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return ensureDirectory(File(downloads, TargetPaths.MUSIC_SUBDIR), TargetPaths.DEFAULT_DISPLAY_PATH)
    }

    @Suppress("DEPRECATION")
    private fun legacyLogsDir(): File {
        ensureLegacyPermission()
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return ensureDirectory(File(downloads, TargetPaths.LOGS_SUBDIR), TargetPaths.LOGS_DISPLAY_PATH)
    }

    private fun ensureDirectory(directory: File, displayPath: String): File {
        if (directory.isDirectory) return directory
        if (directory.mkdirs() || directory.isDirectory) return directory
        throw TargetStoreException(
            zh = "无法创建目标目录：$displayPath",
            en = "Could not create the target folder: $displayPath",
        )
    }

    private fun legacyWrite(
        directory: File,
        displayPath: String,
        displayName: String,
        write: (OutputStream) -> Unit,
    ): String {
        val finalName = FileNames.unique(displayName) { candidate -> File(directory, candidate).exists() }
        val target = File(directory, finalName)
        val temp = File(directory, "$finalName.tmp")
        try {
            FileOutputStream(temp).use { output -> write(output) }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        temp.delete()
        return "$displayPath/$finalName"
    }

    private fun ensureLegacyPermission() {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (granted) return
        BilingualLog.w(LogEvent.STORAGE_PERMISSION_DENIED, "permission" to permission)
        throw TargetStoreException(
            zh = "缺少存储写入权限，请在系统设置中授予后重试",
            en = "Storage write permission is missing; grant it in system settings and retry",
        )
    }

    // ------------------------------------------------------------------- SAF

    private fun safTree(treeUri: String): DocumentFile {
        if (treeUri.isBlank()) {
            throw TargetStoreException(
                zh = "尚未选择目标文件夹",
                en = "No target folder has been selected",
            )
        }
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull()
            ?: throw TargetStoreException(
                zh = "目标文件夹地址无效，请重新选择",
                en = "The target folder address is invalid; choose the folder again",
            )
        runCatching {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val tree = DocumentFile.fromTreeUri(context, uri)
            ?: throw TargetStoreException(
                zh = "无法访问所选目标文件夹，请重新选择",
                en = "The selected target folder is not accessible; choose it again",
            )
        if (!tree.isDirectory()) {
            throw TargetStoreException(
                zh = "所选目标不是文件夹，请重新选择",
                en = "The selected target is not a folder; choose a folder",
            )
        }
        if (!tree.canWrite()) {
            throw TargetStoreException(
                zh = "所选目标文件夹不可写，请重新选择",
                en = "The selected target folder is not writable; choose another folder",
            )
        }
        return tree
    }

    private fun safExists(treeUri: String, displayName: String): Boolean =
        runCatching { safTree(treeUri).findFile(displayName) != null }.getOrDefault(false)

    private fun safWrite(
        treeUri: String,
        displayPath: String,
        displayName: String,
        mimeType: String,
        write: (OutputStream) -> Unit,
    ): String {
        val tree = safTree(treeUri)
        val finalName = FileNames.unique(displayName) { candidate ->
            runCatching { tree.findFile(candidate) != null }.getOrDefault(false)
        }
        val document = tree.createFile(mimeType, finalName)
            ?: throw TargetStoreException(
                zh = "无法在所选文件夹中创建文件：$finalName",
                en = "Could not create a file in the selected folder: $finalName",
            )
        try {
            val output = resolver.openOutputStream(document.uri, "w")
                ?: throw TargetStoreException(
                    zh = "无法写入所选文件夹中的文件：$finalName",
                    en = "Could not write the file in the selected folder: $finalName",
                )
            output.use { stream -> write(stream) }
        } catch (error: Throwable) {
            runCatching { document.delete() }
            throw error
        }
        return "$displayPath/$finalName"
    }

    // -------------------------------------------------------------- failures

    private fun translate(error: Throwable): TargetStoreException = when (error) {
        is TargetStoreException -> error
        is SecurityException -> TargetStoreException(
            zh = "没有权限写入目标目录，请重新选择目标文件夹或授予存储权限",
            en = "No permission to write the target folder; re-select it or grant storage permission",
            cause = error,
        )
        is java.io.IOException -> TargetStoreException(
            zh = "写入目标目录失败：${error.message ?: "输入输出错误"}",
            en = "Failed to write the target folder: ${error.message ?: "I/O error"}",
            cause = error,
        )
        else -> TargetStoreException(
            zh = "保存文件失败：${error.message ?: error.javaClass.simpleName}",
            en = "Failed to save the file: ${error.message ?: error.javaClass.simpleName}",
            cause = error,
        )
    }

    private companion object {
        const val COPY_BUFFER_SIZE: Int = 64 * 1024
    }
}
