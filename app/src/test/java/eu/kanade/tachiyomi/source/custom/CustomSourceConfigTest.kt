package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldBeEmpty
import org.junit.jupiter.api.Test

class CustomSourceConfigTest {

    @Test
    fun `accepts a bounded public HTTPS source definition`() {
        validConfig().validate().shouldBeEmpty()
    }

    @Test
    fun `rejects non-HTTPS and credential-bearing base URLs`() {
        validConfig().copy(baseUrl = "http://manga.example.com").validate() shouldContain
            "Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
        validConfig().copy(baseUrl = "https://user:pass@manga.example.com").validate() shouldContain
            "Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
    }

    @Test
    fun `rejects local and literal IP source hosts`() {
        listOf("https://localhost", "https://manga.local", "https://127.0.0.1", "https://[::1]").forEach { url ->
            validConfig().copy(baseUrl = url).validate() shouldContain
                "Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
        }
    }

    @Test
    fun `rejects URL templates that can escape the configured origin`() {
        listOf("//attacker.example/path", "https://attacker.example/path", "/{host}/path", "/\\\\attacker.example/path").forEach { path ->
            validConfig().copy(searchPath = path).validate() shouldContain
                "The search path must be a same-origin path template."
        }
    }

    @Test
    fun `rejects unsafe selectors and attributes`() {
        validConfig().copy(mangaListSelector = "article:has(img)").validate() shouldContain
            "The manga list selector is empty or uses unsupported/unsafe syntax."
        validConfig().copy(pageImageAttribute = "src onerror=alert(1)").validate() shouldContain
            "Page image attribute must be a simple HTML attribute name."
    }

    @Test
    fun `rejects private image hosts and oversized host lists`() {
        validConfig().copy(allowedImageHosts = setOf("127.0.0.1")).validate() shouldContain
            "Image host '127.0.0.1' is not a valid public DNS hostname."
        validConfig().copy(allowedImageHosts = (1..CustomSourceConfig.MAX_ALLOWED_IMAGE_HOSTS + 1).map { "img$it.example.org" }.toSet())
            .validate() shouldContain "At most ${CustomSourceConfig.MAX_ALLOWED_IMAGE_HOSTS} additional image hosts are allowed."
    }

    private fun validConfig() = CustomSourceConfig(
        name = "Example Manga",
        lang = "en",
        baseUrl = "https://manga.example.com",
        popularPath = "/popular?page={page}",
        searchPath = "/search?q={query}&page={page}",
        mangaListSelector = "article.manga",
        mangaTitleSelector = "h3",
        mangaUrlSelector = "a",
        chapterListSelector = ".chapter-list a",
        chapterTitleSelector = ".chapter-title",
        chapterUrlSelector = "a",
        pageImageSelector = "img.page",
    )
}
