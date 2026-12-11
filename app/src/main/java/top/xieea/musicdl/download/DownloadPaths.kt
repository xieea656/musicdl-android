package top.xieea.musicdl.download

/** Cache file names for partial downloads and downloaded cover art. */
object DownloadPaths {

    const val PART_DIR: String = "downloads"
    const val COVER_DIR: String = "covers"

    fun partFileName(taskId: Long): String = "$taskId.part"

    fun coverFileName(taskId: Long): String = "$taskId.img"
}
