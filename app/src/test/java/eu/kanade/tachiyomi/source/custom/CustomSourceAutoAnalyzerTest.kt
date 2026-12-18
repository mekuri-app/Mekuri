package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class CustomSourceAutoAnalyzerTest {

    @Test
    fun `detects repeated catalog cards and their core selectors`() {
        val document = Jsoup.parse(
            """
                <main>
                  <article class="manga-card">
                    <a class="title" href="/moon-garden"><h2>Moon Garden</h2></a>
                    <img class="cover" data-src="/covers/moon.jpg" alt="Moon Garden">
                  </article>
                  <article class="manga-card">
                    <a class="title" href="/river-stars"><h2>River Stars</h2></a>
                    <img class="cover" data-src="/covers/river.jpg" alt="River Stars">
                  </article>
                  <a class="next-page" href="/popular?page=2">Next</a>
                </main>
            """.trimIndent(),
        )

        val detection = CustomSourceAutoAnalyzer.analyze(document)

        detection?.mangaListSelector shouldBe "article.manga-card"
        detection?.mangaTitleSelector shouldBe "h2"
        detection?.mangaUrlSelector shouldBe "a.title"
        detection?.mangaCoverSelector shouldBe "img.cover"
        detection?.mangaCoverAttribute shouldBe "data-src"
        detection?.nextPageSelector shouldBe "a.next-page"
        detection?.matchingCards shouldBe 2
        detection?.detectedSelectorCount shouldBe 5
    }

    @Test
    fun `does not guess a catalog from a single card or unrelated repeated links`() {
        Jsoup.parse("<article class='manga-card'><a href='/one'><h2>One</h2></a></article>")
            .let(CustomSourceAutoAnalyzer::analyze)
            .shouldBeNull()

        Jsoup.parse("<nav><a href='/one'>One</a><a href='/two'>Two</a></nav>")
            .let(CustomSourceAutoAnalyzer::analyze)
            .shouldBeNull()
    }

    @Test
    fun `keeps optional cover and pagination fields empty when not detected`() {
        val document = Jsoup.parse(
            """
                <ul>
                  <li class="series"><a href="/one"><h3>One</h3></a></li>
                  <li class="series"><a href="/two"><h3>Two</h3></a></li>
                </ul>
            """.trimIndent(),
        )

        val detection = CustomSourceAutoAnalyzer.analyze(document)

        detection?.mangaListSelector shouldBe "li.series"
        detection?.mangaTitleSelector shouldBe "h3"
        detection?.mangaUrlSelector shouldBe "a"
        detection?.mangaCoverSelector shouldBe null
        detection?.nextPageSelector shouldBe null
    }
}
