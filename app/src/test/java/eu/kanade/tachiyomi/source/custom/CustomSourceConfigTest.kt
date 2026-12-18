package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.shouldBe
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class CustomSourceConfigTest {
    @Test
    fun `accepts a declarative same-origin source definition`() {
        validConfig().validate() shouldBe emptyList()
    }

    @Test
    fun `rejects insecure origins and private host forms`() {
        val error = "Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
        validConfig(baseUrl = "http://reader.example.org").validate().contains(error) shouldBe true
        validConfig(baseUrl = "https://127.0.0.1").validate().contains(error) shouldBe true
        validConfig(baseUrl = "https://reader.local").validate().contains(error) shouldBe true
        validConfig(baseUrl = "https://localhost").validate().contains(error) shouldBe true
        validConfig(baseUrl = "https://[::1]").validate().contains(error) shouldBe true
        validConfig(baseUrl = "https://user:pass@reader.example.org").validate().contains(error) shouldBe true
    }

    @Test
    fun `rejects cross-origin templates and executable or pathological selectors`() {
        validConfig(searchPath = "//elsewhere.example.org/search?q={query}").validate()
            .contains("The search path must be a same-origin path template.") shouldBe true
        validConfig(searchPath = "/search?q={unknown").validate()
            .contains("The search path must be a same-origin path template.") shouldBe true
        validConfig(searchPath = "https://elsewhere.example.org/search").validate()
            .contains("The search path must be a same-origin path template.") shouldBe true
        validConfig(mangaListSelector = "div:has(script)").validate()
            .contains("The manga list selector is empty or uses unsupported/unsafe syntax.") shouldBe true
        validConfig(mangaTitleSelector = ":matches((a+)+)").validate()
            .contains("The manga title selector is empty or uses unsupported/unsafe syntax.") shouldBe true
    }

    @Test
    fun `requires operational catalog paths`() {
        val errors = validConfig().copy(popularPath = "", searchPath = "").validate()
        errors.contains("Popular path is required.") shouldBe true
        errors.contains("Search path is required.") shouldBe true
    }

    @Test
    fun `rejects base paths and excessive image host allowlists`() {
        val pathError = "Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment."
        validConfig(baseUrl = "https://reader.example.org/catalog").validate().contains(pathError) shouldBe true

        val excessiveHosts = (0..CustomSourceConfig.MAX_ALLOWED_IMAGE_HOSTS)
            .map { "images$it.example.org" }
            .toSet()
        validConfig().copy(allowedImageHosts = excessiveHosts).validate()
            .contains("At most ${CustomSourceConfig.MAX_ALLOWED_IMAGE_HOSTS} additional image hosts are allowed.") shouldBe true

        val tooLongHost = "a.".repeat(127) + "a"
        validConfig().copy(allowedImageHosts = setOf(tooLongHost)).validate()
            .any { it.contains("Image host") && it.contains("not a valid public DNS hostname") } shouldBe true
        validConfig().copy(allowedImageHosts = setOf("127.0.0.1")).validate()
            .any { it.contains("127.0.0.1") && it.contains("not a valid public DNS hostname") } shouldBe true
    }

    @Test
    fun `source enable preference defaults on for existing backups`() {
        val config = validConfig()
        val legacyJson = Json { encodeDefaults = false }.encodeToString(config)
        Json.decodeFromString<CustomSourceConfig>(legacyJson).enabled shouldBe true

        val encoded = Json.encodeToString(config.copy(enabled = false))
        Json.decodeFromString<CustomSourceConfig>(encoded).enabled shouldBe false
    }

    @Test
    fun `serializes configs for backup and transfer without executable payloads`() {
        val original = validConfig()
        val encoded = Json.encodeToString(original)

        Json.decodeFromString<CustomSourceConfig>(encoded) shouldBe original
        encoded.contains("javascript", ignoreCase = true) shouldBe false
    }

    @Test
    fun `rejects unsafe selector attributes`() {
        validConfig().copy(pageImageAttribute = "src onerror=alert(1)").validate()
            .contains("Page image attribute must be a simple HTML attribute name.") shouldBe true
    }

    private fun validConfig(
        baseUrl: String = "https://reader.example.org",
        searchPath: String = "/search?q={query}&page={page}",
        mangaListSelector: String = "article.manga",
        mangaTitleSelector: String = "h2 a",
    ) = CustomSourceConfig(
        name = "Example Reader",
        lang = "en",
        baseUrl = baseUrl,
        popularPath = "/popular?page={page}",
        searchPath = searchPath,
        mangaListSelector = mangaListSelector,
        mangaTitleSelector = mangaTitleSelector,
        mangaUrlSelector = "h2 a",
        mangaCoverSelector = "img.cover",
        chapterListSelector = "ul.chapters > li",
        chapterTitleSelector = "a",
        chapterUrlSelector = "a",
        pageImageSelector = "img.page",
    )
}
