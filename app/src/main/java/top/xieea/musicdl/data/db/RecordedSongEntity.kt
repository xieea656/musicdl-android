package top.xieea.musicdl.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One search result belonging to a [SearchRecordEntity]. The opaque [raw]
 * payload is kept because resolving a download later needs the exact
 * source-specific catalogue record that produced the hit.
 */
@Entity(
    tableName = "recorded_songs",
    foreignKeys = [
        ForeignKey(
            entity = SearchRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["recordId"])],
)
data class RecordedSongEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val recordId: Long,
    /** Zero-based position inside the search result list. */
    val position: Int,
    val hitId: String,
    val source: String,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val coverUrl: String,
    val year: String,
    val qualityHint: String,
    val raw: String,
)
