package top.xieea.musicdl.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Read/write access to the persisted search history. */
@Dao
interface SearchDao {

    @Insert
    suspend fun insertRecord(record: SearchRecordEntity): Long

    @Insert
    suspend fun insertSongs(songs: List<RecordedSongEntity>)

    @Query("SELECT * FROM search_records ORDER BY createdAt DESC, id DESC")
    fun historyFlow(): Flow<List<SearchRecordEntity>>

    @Query("SELECT * FROM recorded_songs WHERE recordId = :recordId ORDER BY position ASC, id ASC")
    fun songsFlow(recordId: Long): Flow<List<RecordedSongEntity>>

    @Query("SELECT * FROM search_records WHERE id = :id LIMIT 1")
    suspend fun record(id: Long): SearchRecordEntity?

    @Query("DELETE FROM search_records WHERE id = :id")
    suspend fun deleteRecord(id: Long)

    @Query("DELETE FROM search_records")
    suspend fun deleteAllRecords(): Int

    @Query("SELECT COUNT(*) FROM search_records")
    suspend fun countRecords(): Int
}
