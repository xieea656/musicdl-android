package top.xieea.musicdl.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * App database (`musicdl.db`, schema version 1).
 *
 * - [SearchDao] keeps every search and its results (history requirement).
 * - [DownloadDao] is the source of truth for the download queue, so the
 *   foreground service can keep downloading while the UI is on another page.
 */
@Database(
    entities = [
        SearchRecordEntity::class,
        RecordedSongEntity::class,
        DownloadTaskEntity::class,
    ],
    version = MusicDlDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class MusicDlDatabase : RoomDatabase() {

    abstract fun searchDao(): SearchDao

    abstract fun downloadDao(): DownloadDao

    companion object {
        const val VERSION: Int = 1
        const val NAME: String = "musicdl.db"

        fun build(context: Context): MusicDlDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                MusicDlDatabase::class.java,
                NAME,
            ).build()
    }
}
