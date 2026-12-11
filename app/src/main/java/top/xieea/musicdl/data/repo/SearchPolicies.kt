package top.xieea.musicdl.data.repo

import top.xieea.musicdl.core.model.SearchResponse
import top.xieea.musicdl.core.model.SourceIds

/**
 * Pure decision helpers for the search workstream, extracted from the
 * repository so the behaviour is testable on the JVM.
 */
object SearchPolicies {

    const val MIN_LIMIT: Int = 1
    const val MAX_LIMIT: Int = 50
    const val MAX_KEYWORD_LENGTH: Int = 120

    /** Collapses whitespace and caps the keyword length (search APIs and logs stay readable). */
    fun normalizeKeyword(keyword: String): String {
        val collapsed = keyword.replace(Regex("\\s+"), " ").trim()
        return if (collapsed.length <= MAX_KEYWORD_LENGTH) collapsed else collapsed.substring(0, MAX_KEYWORD_LENGTH)
    }

    /**
     * Uses the sources requested by the caller; falls back to the settings list
     * when the caller passes none, and always restricts the result to the
     * registered [SourceIds.ALL] order. Never returns an empty list.
     */
    fun effectiveSources(requested: List<String>, fromSettings: List<String>): List<String> {
        val candidates = requested.ifEmpty { fromSettings }
        return SourceIds.ALL.filter { it in candidates }.ifEmpty { SourceIds.DEFAULT_ENABLED }
    }

    fun clampLimit(limit: Int): Int = limit.coerceIn(MIN_LIMIT, MAX_LIMIT)

    /**
     * Every search that actually reached the engine is kept, including empty
     * result sets. A hard engine failure with no usable results is not stored,
     * so the history never fills up with broken records.
     */
    fun shouldPersist(response: SearchResponse): Boolean = response.ok || response.results.isNotEmpty()

    fun describe(response: SearchResponse): String =
        response.message.ifBlank {
            if (response.results.isEmpty()) "engine returned no results" else "partial result"
        }
}
