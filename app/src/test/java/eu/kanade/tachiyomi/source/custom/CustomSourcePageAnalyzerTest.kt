package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class CustomSourcePageAnalyzerTest {

    @Test
    fun `detects semantically named detail fields and title`() {
        val document = Jsoup.parse(
            """
                <main>
                  <h1>Moon Garden</h1>
                  <section class="synopsis">A long story about a garden on the moon and the people who care for it.</section>
                  <div class="author">A. Writer</div>
                  <div class="artist">B. Artist</div>
                  <div class="genres">Fantasy, Drama</div>
                </main>
            """.trimIndent(),
        )

        val detection = CustomSourcePageAnalyzer.analyzeDetails(document)

        detection?.detailTitleSelector shouldBe "h1"
        detection?.descriptionSelector shouldBe "section.synopsis"
        detection?.authorSelector shouldBe "div.author"
        detection?.artistSelector shouldBe "div.artist"
        detection?.genreSelector shouldBe "div.genres"
        detection?.detectedFieldCount shouldBe 5
    }

    @Test
    fun `detects repeated chapter links as a chapter list`() {
        val document = Jsoup.parse(
            """
                <ul>
                  <li class="chapter-row"><a href="/chapter-1">Chapter 1</a></li>
                  <li class="chapter-row"><a href="/chapter-2">Chapter 2</a></li>
                  <li class="chapter-row"><a href="/chapter-3">Chapter 3</a></li>
                </ul>
            """.trimIndent(),
        )

        val detection = CustomSourcePageAnalyzer.analyzeChapterList(document)

        detection?.chapterListSelector shouldBe "li.chapter-row"
        detection?.chapterTitleSelector shouldBe "a"
        detection?.chapterUrlSelector shouldBe "a"
        detection?.matchingChapters shouldBe 3
    }

    @Test
    fun `detects lazy reader images but rejects data and script image values`() {
        val document = Jsoup.parse(
            """
                <main class="reader-pages">
                  <img class="page-image" src="data:image/gif;base64,AA" data-src="/pages/1.jpg">
                  <img class="page-image" src="javascript:void(0)" data-src="/pages/2.jpg">
                  <img class="page-image" src="blob:temporary" data-src="/pages/3.jpg">
                </main>
            """.trimIndent(),
        )

        val detection = CustomSourcePageAnalyzer.analyzeReaderPages(document)

        detection?.pageImageSelector shouldBe "img.page-image"
        detection?.pageImageAttribute shouldBe "data-src"
    }

    @Test
    fun `does not invent detail or reader selectors without relevant content`() {
        val document = Jsoup.parse("<main><h2>Welcome</h2><p>Catalog overview</p></main>")

        CustomSourcePageAnalyzer.analyzeDetails(document).shouldBeNull()
        CustomSourcePageAnalyzer.analyzeReaderPages(document).shouldBeNull()
    }
}
