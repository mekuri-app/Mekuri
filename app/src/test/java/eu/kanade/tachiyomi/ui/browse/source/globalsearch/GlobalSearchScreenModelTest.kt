package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class GlobalSearchScreenModelTest {

    @Test
    fun `uses metadata aliases only for the query that opened the search`() {
        val aliases = listOf("Alternative title", "Other spelling")

        aliasesForInitialQuery("Canonical title", aliases, "Canonical title") shouldBe aliases
        aliasesForInitialQuery("Canonical title", aliases, "Different manual query") shouldBe emptyList()
    }

    @Test
    fun `uses author fallbacks only for the initial query`() {
        aliasesForInitialQuery(
            "Canonical title",
            listOf("Author Name"),
            "Canonical title",
        ) shouldBe listOf("Author Name")
        aliasesForInitialQuery("Canonical title", listOf("Author Name"), "Manual query") shouldBe emptyList()
    }

    @Test
    fun `author matching accepts exact writer or artist names from joined credits`() {
        matchesAuthorSearchQuery("Writer One, Writer Two", null, "writer-two") shouldBe true
        matchesAuthorSearchQuery(null, "Artist Name", "  ARTIST NAME  ") shouldBe true
        matchesAuthorSearchQuery("Writer One", "Artist Name", "Writer") shouldBe false
    }

    @Test
    fun `matches the initial query without case or surrounding whitespace differences`() {
        aliasesForInitialQuery(
            initialQuery = "Canonical title",
            aliases = listOf("Canonical title", "Alias"),
            query = "  CANONICAL TITLE  ",
        ) shouldBe listOf("Alias")
    }
}
