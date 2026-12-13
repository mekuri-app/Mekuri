package app.mekuri.extension.source

import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SandboxSourceTest {
    private val sourceInfo = SandboxResponse.Source(5, "Example", "en", true)

    @Test
    fun `search details chapters and pages stay data only`() = runBlocking {
        val requests = mutableListOf<SandboxRequest.Request>()
        val source = SandboxSource("example.package", sourceInfo) { request ->
            requests += request
            val (json, kind) = when (request) {
                is SandboxRequest.Search -> """{"type":"manga_page","version":1,"manga":[{"ref":"https://remote.example/title","title":"Title","coverRef":"http://127.0.0.1/secret"}],"hasNextPage":true}""" to SandboxResponse.Kind.MANGA_PAGE
                is SandboxRequest.Details -> """{"type":"details","version":1,"manga":{"ref":"https://remote.example/title","title":"Updated","author":"Author"}}""" to SandboxResponse.Kind.DETAILS
                is SandboxRequest.Chapters -> """{"type":"chapters","version":1,"chapters":[{"ref":"chapter-1","name":"Chapter 1","number":1.5}]}""" to SandboxResponse.Kind.CHAPTERS
                is SandboxRequest.Pages -> """{"type":"pages","version":1,"pages":["https://127.0.0.1/image"]}""" to SandboxResponse.Kind.PAGES
                else -> error("Unexpected request")
            }
            SandboxResponse.decode(json, kind)
        }
        val results = source.getSearchManga(2, "query", FilterList())
        results.hasNextPage shouldBe true
        val manga = results.mangas.single()
        manga.title shouldBe "Title"
        manga.thumbnail_url shouldBe null
        manga.url.startsWith("mekuri-sandbox-ref:") shouldBe true
        manga.status = SManga.COMPLETED
        manga.genre = "Existing genre"
        val existing = SChapter.create().apply {
            url = SandboxSourceIdentity.encodeReference(source.id, "chapter-1")
            name = "Old name"
            date_upload = 1234
            scanlator = "Existing scanlator"
        }
        val updated = source.getMangaUpdate(manga, listOf(existing), fetchDetails = true, fetchChapters = true)
        updated.manga.title shouldBe "Updated"
        updated.manga.author shouldBe "Author"
        updated.manga.status shouldBe SManga.COMPLETED
        updated.manga.genre shouldBe "Existing genre"
        updated.manga.url shouldBe manga.url
        updated.manga.initialized shouldBe true
        updated.chapters.single().chapter_number shouldBe 1.5f
        updated.chapters.single().date_upload shouldBe 1234L
        updated.chapters.single().scanlator shouldBe "Existing scanlator"
        val pages = source.getPageList(updated.chapters.single())
        pages.single().url.startsWith("mekuri-sandbox-ref:") shouldBe true
        pages.single().imageUrl shouldBe null
        requests shouldBe listOf(
            SandboxRequest.Search(5, 2, "query"),
            SandboxRequest.Details(5, "https://remote.example/title"),
            SandboxRequest.Chapters(5, "https://remote.example/title"),
            SandboxRequest.Pages(5, "chapter-1"),
        )
        Unit
    }

    @Test
    fun `rejects filters mismatched details and unsupported latest`() = runBlocking {
        val source = SandboxSource("example.package", sourceInfo.copy(supportsLatest = false)) {
            SandboxResponse.decode(
                """{"type":"details","version":1,"manga":{"ref":"other","title":"Different"}}""",
                SandboxResponse.Kind.DETAILS,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { source.getSearchManga(1, "", FilterList(object : Filter.CheckBox("test") {})) }
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { source.getLatestUpdates(1) } }
        val manga = SManga.create().apply {
            url = SandboxSourceIdentity.encodeReference(source.id, "original")
            title = "Original"
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { source.getMangaUpdate(manga, emptyList(), true, false) }
        }
        Unit
    }

    @Test
    fun `source and opaque reference identities are deterministic scoped and canonical`() {
        val source = SandboxSourceIdentity.id("example.package", 5)
        source shouldBe SandboxSourceIdentity.id("example.package", 5)
        (source == SandboxSourceIdentity.id("example.package", 6)) shouldBe false
        (source == SandboxSourceIdentity.id("other.package", 5)) shouldBe false
        val reference = "https://example.com/漫畫?q=test"
        val token = SandboxSourceIdentity.encodeReference(source, reference)
        SandboxSourceIdentity.decodeReference(source, token) shouldBe reference
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.decodeReference(source + 1, token) }
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.decodeReference(source, "$token=") }
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.decodeReference(source, "https://example.com") }
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.encodeReference(source, "bad\u0000") }
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.id("../bad", 5) }
        assertThrows(IllegalArgumentException::class.java) { SandboxSourceIdentity.id("example.package", 0) }
    }
}
