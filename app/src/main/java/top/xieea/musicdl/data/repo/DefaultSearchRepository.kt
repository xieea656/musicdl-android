package top.xieea.musicdl.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import top.xieea.musicdl.core.bridge.PythonBridge
import top.xieea.musicdl.core.contracts.SearchRepositoryApi
import top.xieea.musicdl.core.contracts.SettingsRepositoryApi
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.RecordedSong
import top.xieea.musicdl.core.model.SearchRecord
import top.xieea.musicdl.data.db.toEntity
import top.xieea.musicdl.data.db.toRecord
import top.xieea.musicdl.data.db.toSong
import top.xieea.musicdl.data.db.MusicDlDatabase
import top.xieea.musicdl.data.db.SearchRecordEntity
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent

/**
 * Search history + cross-source search.
 *
 * Every successful search is persisted atomically (one record row plus its
 * result rows in a single Room transaction), so the history and the ability to
 * download a previously found song both survive process restarts.
 */
class DefaultSearchRepository(
    private val database: MusicDlDatabase,
    private val settings: SettingsRepositoryApi,
) : SearchRepositoryApi {

    private val dao = database.searchDao()

    override val history: Flow<List<SearchRecord>> =
        dao.historyFlow().map { records -> records.map { it.toRecord() } }

    override fun songs(recordId: Long): Flow<List<RecordedSong>> =
        dao.songsFlow(recordId).map { songs -> songs.map { it.toSong() } }

    override suspend fun getRecord(recordId: Long): SearchRecord? = dao.record(recordId)?.toRecord()

    override suspend fun search(
        keyword: String,
        sources: List<String>,
        limitPerSource: Int,
    ): Result<SearchRecord> {
        val normalizedKeyword = SearchPolicies.normalizeKeyword(keyword)
        if (normalizedKeyword.isBlank()) {
            return Result.failure(SearchFailureException("keyword must not be empty"))
        }
        val snapshot = runCatching { settings.snapshot() }.getOrDefault(AppSettings())
        val effectiveSources = SearchPolicies.effectiveSources(sources, snapshot.sources)
        val effectiveLimit = SearchPolicies.clampLimit(limitPerSource)

        BilingualLog.i(
            LogEvent.SEARCH_START,
            "keyword" to normalizedKeyword,
            "sources" to effectiveSources.joinToString(","),
            "limit" to effectiveLimit.toString(),
        )
        val response = PythonBridge.search(normalizedKeyword, effectiveSources, effectiveLimit)
        response.errors.forEach { error ->
            BilingualLog.w(
                LogEvent.SOURCE_FAILED,
                "source" to error.source,
                "error" to error.message,
            )
        }
        if (!SearchPolicies.shouldPersist(response)) {
            val reason = SearchPolicies.describe(response)
            BilingualLog.e(
                LogEvent.SEARCH_FAILED,
                "keyword" to normalizedKeyword,
                "error" to reason,
            )
            return Result.failure(SearchFailureException(reason))
        }

        val createdAt = System.currentTimeMillis()
        val recordEntity = SearchRecordEntity(
            keyword = normalizedKeyword,
            createdAt = createdAt,
            sources = effectiveSources,
            resultCount = response.results.size,
        )
        val recordId = runCatching {
            database.withTransaction {
                val newId = dao.insertRecord(recordEntity)
                if (response.results.isNotEmpty()) {
                    dao.insertSongs(
                        response.results.mapIndexed { index, hit -> hit.toEntity(newId, index) },
                    )
                }
                newId
            }
        }.getOrElse { error ->
            BilingualLog.exception(
                LogEvent.SEARCH_FAILED,
                error,
                "keyword" to normalizedKeyword,
                "error" to (error.message ?: error.javaClass.simpleName),
            )
            return Result.failure(error)
        }

        BilingualLog.i(
            LogEvent.SEARCH_DONE,
            "keyword" to normalizedKeyword,
            "results" to response.results.size.toString(),
            "failed" to response.errors.size.toString(),
            "elapsed" to response.elapsedMs.toString(),
        )
        BilingualLog.d(
            LogEvent.HISTORY_SAVED,
            "recordId" to recordId.toString(),
            "keyword" to normalizedKeyword,
            "results" to response.results.size.toString(),
        )
        return Result.success(
            SearchRecord(
                id = recordId,
                keyword = normalizedKeyword,
                createdAt = createdAt,
                sources = effectiveSources,
                resultCount = response.results.size,
            ),
        )
    }

    override suspend fun deleteRecord(recordId: Long) {
        dao.deleteRecord(recordId)
        BilingualLog.i(LogEvent.HISTORY_DELETED, "recordId" to recordId.toString())
    }

    override suspend fun clearHistory() {
        val count = dao.countRecords()
        dao.deleteAllRecords()
        BilingualLog.i(LogEvent.HISTORY_CLEARED, "count" to count.toString())
    }
}
