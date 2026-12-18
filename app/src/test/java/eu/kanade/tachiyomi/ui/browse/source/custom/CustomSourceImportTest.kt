package eu.kanade.tachiyomi.ui.browse.source.custom

import eu.kanade.tachiyomi.source.custom.CustomSourceConfig
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CustomSourceImportTest {

    @Test
    fun `merges valid definitions`() {
        val existing = listOf(validConfig("Existing"))
        val incoming = listOf(validConfig("Incoming"))

        mergeCustomSourceDefinitions(existing, incoming) shouldBe existing + incoming
    }

    @Test
    fun `rejects duplicate source identities in import`() {
        val error = shouldThrow<IllegalArgumentException> {
            mergeCustomSourceDefinitions(emptyList(), listOf(validConfig("Same"), validConfig("Same")))
        }

        error.message shouldBe "The import contains duplicate source identities."
    }

    @Test
    fun `rejects identities already present`() {
        val error = shouldThrow<IllegalArgumentException> {
            mergeCustomSourceDefinitions(listOf(validConfig("Existing")), listOf(validConfig("Existing")))
        }

        error.message shouldBe "A source with the same name and language already exists."
    }

    @Test
    fun `rechecks source count at import confirmation`() {
        val existing = (1..CustomSourceConfig.MAX_SOURCE_COUNT).map { validConfig("Existing $it") }
        val error = shouldThrow<IllegalArgumentException> {
            mergeCustomSourceDefinitions(existing, listOf(validConfig("Incoming")))
        }

        error.message shouldBe "The source limit is ${CustomSourceConfig.MAX_SOURCE_COUNT} definitions."
    }

    @Test
    fun `rejects invalid imported definitions`() {
        val error = shouldThrow<IllegalArgumentException> {
            mergeCustomSourceDefinitions(emptyList(), listOf(validConfig("Invalid").copy(baseUrl = "http://reader.example.org")))
        }

        error.message shouldBe "Invalid: Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
    }

    private fun validConfig(name: String) = CustomSourceConfig(
        name = name,
        lang = "en",
        baseUrl = "https://reader.example.org",
        popularPath = "/popular?page={page}",
        searchPath = "/search?q={query}&page={page}",
        mangaListSelector = "article.manga",
        mangaTitleSelector = "h2 a",
        mangaUrlSelector = "h2 a",
        chapterListSelector = "ul.chapters > li",
        chapterTitleSelector = "a",
        chapterUrlSelector = "a",
        pageImageSelector = "img.page",
    )
}
