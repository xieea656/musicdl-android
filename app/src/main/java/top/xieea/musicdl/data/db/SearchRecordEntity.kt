package top.xieea.musicdl.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One persisted search action (the app keeps every search forever until the
 * user deletes it, requirement: history survives restarts).
 */
@Entity(
    tableName = "search_records",
    indices = [Index(value = ["createdAt"])],
)
data class SearchRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val keyword: String,
    val createdAt: Long,
    /** Enabled source ids, stored through [Converters]. */
    val sources: List<String>,
    val resultCount: Int,
)
