package top.xieea.musicdl.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.core.model.SearchError
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchResponse
import top.xieea.musicdl.core.model.SourceIds

class SearchPoliciesTest {

    @Test
    fun `keyword is trimmed and whitespace is collapsed`() {
        assertEquals("jay chou", SearchPolicies.normalizeKeyword("  jay   chou \n"))
        assertEquals("", SearchPolicies.normalizeKeyword("   "))
    }

    @Test
    fun `keyword is capped to keep logs and requests readable`() {
        val long = "a".repeat(500)
        assertEquals(SearchPolicies.MAX_KEYWORD_LENGTH, SearchPolicies.normalizeKeyword(long).length)
    }

    @Test
    fun `requested sources win and unknown sources are dropped`() {
        assertEquals(
            listOf("kuwo", "qq"),
            SearchPolicies.effectiveSources(listOf("qq", "bogus", "kuwo"), listOf("netease")),
        )
    }

    @Test
    fun `empty request falls back to the settings selection`() {
        assertEquals(
            listOf("netease", "migu"),
            SearchPolicies.effectiveSources(emptyList(), listOf("netease", "migu")),
        )
    }

    @Test
    fun `an empty result always falls back to the default sources`() {
        assertEquals(SourceIds.DEFAULT_ENABLED, SearchPolicies.effectiveSources(emptyList(), emptyList()))
        assertEquals(SourceIds.DEFAULT_ENABLED, SearchPolicies.effectiveSources(listOf("bogus"), emptyList()))
    }

    @Test
    fun `limit is clamped to a sane range`() {
        assertEquals(1, SearchPolicies.clampLimit(0))
        assertEquals(1, SearchPolicies.clampLimit(-5))
        assertEquals(50, SearchPolicies.clampLimit(500))
        assertEquals(10, SearchPolicies.clampLimit(10))
    }

    @Test
    fun `successful and partial searches are persisted`() {
        assertTrue(SearchPolicies.shouldPersist(response(ok = true, results = emptyList())))
        assertTrue(SearchPolicies.shouldPersist(response(ok = true, results = listOf(hit()))))
        assertTrue(SearchPolicies.shouldPersist(response(ok = false, results = listOf(hit()))))
        assertFalse(SearchPolicies.shouldPersist(response(ok = false, results = emptyList())))
    }

    @Test
    fun `failure description prefers the engine message`() {
        assertEquals("engine down", SearchPolicies.describe(response(ok = false, message = "engine down")))
        assertEquals(
            "engine returned no results",
            SearchPolicies.describe(response(ok = false, results = emptyList())),
        )
    }

    private fun hit(): SearchHit = SearchHit(source = "kuwo", sourceId = "1", title = "t", raw = "{}")

    private fun response(
        ok: Boolean,
        results: List<SearchHit> = emptyList(),
        message: String = "",
    ): SearchResponse = SearchResponse(
        ok = ok,
        keyword = "kw",
        results = results,
        errors = if (ok) emptyList() else listOf(SearchError(source = "engine", message = message)),
        message = message,
    )
}
