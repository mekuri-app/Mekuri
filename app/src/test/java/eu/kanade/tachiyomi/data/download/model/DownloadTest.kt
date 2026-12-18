package eu.kanade.tachiyomi.data.download.model

import eu.kanade.tachiyomi.source.model.Page
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

class DownloadTest {
    @Test
    fun `await pages suspends without polling until downloader publishes them`() = runTest {
        val download = Download(
            source = mockk(relaxed = true),
            manga = mockk<Manga>(relaxed = true),
            chapter = mockk<Chapter>(relaxed = true),
        )

        val pagesDeferred = async { download.awaitPages() }
        runCurrent()
        pagesDeferred.isCompleted shouldBe false

        val pages = listOf(Page(0))
        download.pages = pages
        pagesDeferred.await() shouldBe pages
    }
}
