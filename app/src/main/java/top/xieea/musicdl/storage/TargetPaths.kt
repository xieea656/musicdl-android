package top.xieea.musicdl.storage

/**
 * Location constants for the default flat target layout.
 *
 * Files are stored flat inside `Download/Music` so file managers and other
 * music players can find them without the app.
 */
object TargetPaths {

    /** Human readable path shown in the UI for the default target. */
    const val DEFAULT_DISPLAY_PATH: String = "Download/Music"

    /** Public Downloads directory name (`Environment.DIRECTORY_DOWNLOADS`). */
    const val DOWNLOAD_DIR: String = "Download"

    /** Flat music sub folder of the public Downloads directory. */
    const val MUSIC_SUBDIR: String = "Music"

    /** Folder user-visible log exports are copied to. */
    const val LOGS_SUBDIR: String = "MusicdlLogs"

    /** `RELATIVE_PATH` value used with the MediaStore Downloads collection (needs trailing slash). */
    const val DOWNLOADS_RELATIVE_PATH: String = "Download/Music/"

    /** Human readable path of the exported-log folder. */
    const val LOGS_DISPLAY_PATH: String = "Download/MusicdlLogs"

    /** `RELATIVE_PATH` value for exported logs (needs trailing slash). */
    const val LOGS_RELATIVE_PATH: String = "Download/MusicdlLogs/"
}
