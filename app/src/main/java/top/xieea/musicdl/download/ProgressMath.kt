package top.xieea.musicdl.download

/** Pure progress/percentage arithmetic used by the engine and its notification. */
object ProgressMath {

    /** How often the persisted progress is refreshed while streaming. */
    const val DB_UPDATE_INTERVAL_MS: Long = 500L

    /** How often the foreground notification is refreshed. */
    const val NOTIFICATION_INTERVAL_MS: Long = 1_000L

    /** How often a progress line is written to the bilingual log. */
    const val LOG_INTERVAL_MS: Long = 5_000L

    /** `null` when the total size is unknown (indeterminate progress). */
    fun percent(progress: Long, total: Long): Int? {
        if (total <= 0L) return null
        if (progress <= 0L) return 0
        if (progress >= total) return 100
        return ((progress * 100.0) / total.toDouble()).toInt().coerceIn(0, 100)
    }

    /**
     * Aggregate percentage over several tasks; tasks with an unknown total are
     * ignored. `null` when no task knows its total size.
     */
    fun aggregatePercent(entries: List<Pair<Long, Long>>): Int? {
        val known = entries.filter { it.second > 0L }
        if (known.isEmpty()) return null
        var total = 0L
        var done = 0L
        known.forEach { (progress, expected) ->
            total += expected
            done += progress.coerceIn(0L, expected)
        }
        return percent(done, total)
    }

    fun bytesPerSecond(bytes: Long, elapsedMs: Long): Long {
        if (bytes <= 0L || elapsedMs <= 0L) return 0L
        return (bytes.toDouble() * 1000.0 / elapsedMs.toDouble()).toLong()
    }

    fun speedKibPerSecond(bytesPerSecond: Long): Long =
        if (bytesPerSecond <= 0L) 0L else bytesPerSecond / 1024L

    fun shouldEmit(nowMs: Long, lastEmitMs: Long, intervalMs: Long): Boolean =
        intervalMs <= 0L || nowMs - lastEmitMs >= intervalMs
}
