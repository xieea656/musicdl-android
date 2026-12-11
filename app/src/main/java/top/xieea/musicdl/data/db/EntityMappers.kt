package top.xieea.musicdl.data.db

import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.core.model.RecordedSong
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchRecord

/** Persisted status string -> model enum, resilient against corrupt values. */
val DownloadTaskEntity.downloadStatus: DownloadStatus
    get() = DownloadStatus.fromName(status)

/**
 * Mapping between Room entities and the UI-facing models declared in
 * `core/model`. Pure Kotlin, covered by JVM unit tests.
 */
object EntityMappers {

    fun SearchRecordEntity.toRecord(): SearchRecord = SearchRecord(
        id = id,
        keyword = keyword,
        createdAt = createdAt,
        sources = sources,
        resultCount = resultCount,
    )

    fun RecordedSongEntity.toSong(): RecordedSong = RecordedSong(
        id = id,
        recordId = recordId,
        hit = SearchHit(
            id = hitId,
            source = source,
            sourceId = sourceId,
            title = title,
            artist = artist,
            album = album,
            durationSec = durationSec,
            coverUrl = coverUrl,
            year = year,
            qualityHint = qualityHint,
            raw = raw,
        ),
    )

    fun SearchHit.toEntity(recordId: Long, position: Int): RecordedSongEntity = RecordedSongEntity(
        recordId = recordId,
        position = position,
        hitId = id,
        source = source,
        sourceId = sourceId,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        coverUrl = coverUrl,
        year = year,
        qualityHint = qualityHint,
        raw = raw,
    )

    fun DownloadTaskEntity.toTask(): DownloadTask = DownloadTask(
        id = id,
        source = source,
        sourceId = sourceId,
        title = title,
        artist = artist,
        album = album,
        coverUrl = coverUrl,
        ext = ext,
        qualityLabel = qualityLabel,
        status = downloadStatus,
        progressBytes = progressBytes,
        totalBytes = totalBytes,
        bytesPerSecond = bytesPerSecond,
        fileName = fileName,
        targetDisplayPath = targetDisplayPath,
        errorZh = errorZh,
        errorEn = errorEn,
        createdAt = createdAt,
        updatedAt = updatedAt,
        finishedAt = finishedAt,
    )

    /** Rebuilds the catalogue hit needed for a later resolve call. */
    fun DownloadTaskEntity.toSearchHit(): SearchHit = SearchHit(
        id = "",
        source = source,
        sourceId = sourceId,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        coverUrl = coverUrl,
        year = year,
        qualityHint = qualityLabel,
        raw = sourceRaw,
    )
}
