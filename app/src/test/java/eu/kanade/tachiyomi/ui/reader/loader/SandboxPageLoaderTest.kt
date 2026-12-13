package eu.kanade.tachiyomi.ui.reader.loader

import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import app.mekuri.extension.source.SandboxSource
import app.mekuri.extension.source.SandboxSourceIdentity
import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

class SandboxPageLoaderTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `reader uses bounded source media caches it and retries`() = runBlocking {
        val fetches = AtomicInteger()
        val tempFiles = mutableListOf<File>()
        val source = SandboxSource(
            "example.package",
            SandboxResponse.Source(5, "Example", "en", false),
            media = { request ->
                request shouldBe SandboxRequest.Media(5, "page")
                fetches.incrementAndGet()
                File.createTempFile("sandbox-", ".tmp", directory.toFile()).apply {
                    writeText("fixture image")
                    tempFiles.add(this)
                }
            },
        ) { request ->
            request shouldBe SandboxRequest.Pages(5, "chapter")
            SandboxResponse.decode("""{"type":"pages","version":1,"pages":["page"]}""", SandboxResponse.Kind.PAGES)
        }
        val chapter = ReaderChapter(
            ChapterImpl().apply {
                url = SandboxSourceIdentity.encodeReference(source.id, "chapter")
                name = "Chapter"
            },
        )
        val cache = FakeCache(directory.toFile())
        val loader = SandboxPageLoader(chapter, source, cache)
        try {
            val page = loader.getPages().single()
            loader.loadPage(page)
            page.status shouldBe Page.State.Ready
            page.stream!!.invoke().bufferedReader().use { it.readText() } shouldBe "fixture image"
            tempFiles.single().exists() shouldBe false
            loader.loadPage(page)
            fetches.get() shouldBe 1
            loader.retryPage(page)
            withTimeout(5_000) { page.statusFlow.first { it == Page.State.Ready } }
            fetches.get() shouldBe 2
            tempFiles.all { !it.exists() } shouldBe true
        } finally {
            loader.recycle()
        }
        Unit
    }

    @Test
    fun `failed media is not marked ready or kept as a temporary file`() = runBlocking {
        val temp = directory.resolve("partial").toFile()
        val source = SandboxSource(
            "example.package",
            SandboxResponse.Source(5, "Example", "en", false),
            media = { temp.apply { writeText("partial") } },
        ) {
            SandboxResponse.decode("""{"type":"pages","version":1,"pages":["page"]}""", SandboxResponse.Kind.PAGES)
        }
        val chapter = ReaderChapter(
            ChapterImpl().apply {
                url = SandboxSourceIdentity.encodeReference(source.id, "chapter")
                name = "Chapter"
            },
        )
        val cache = object : SandboxPageCache {
            override fun contains(key: String) = false
            override fun put(key: String, file: File): Unit = throw IOException("cache failed")
            override fun file(key: String): File = error("not cached")
        }
        val loader = SandboxPageLoader(chapter, source, cache)
        try {
            val page = loader.getPages().single()
            loader.loadPage(page)
            (page.status is Page.State.Error) shouldBe true
            page.stream shouldBe null
            temp.exists() shouldBe false
        } finally {
            loader.recycle()
        }
        Unit
    }

    private class FakeCache(private val directory: File) : SandboxPageCache {
        private val entries = mutableMapOf<String, File>()
        override fun contains(key: String) = entries[key]?.exists() == true
        override fun put(key: String, file: File) {
            val target = entries.getOrPut(key) { File.createTempFile("cached-", ".bin", directory) }
            file.copyTo(target, overwrite = true)
        }
        override fun file(key: String) = entries.getValue(key)
    }
}
