package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class CustomSourceSelectorAnalyzerTest {

    @Test
    fun `suggests reusable class selectors with preview text and match counts`() {
        val document = Jsoup.parse(
            """
                <html><body>
                  <article class="manga-card"><h2>Moon Garden</h2><a href="/moon">Read</a></article>
                  <article class="manga-card"><h2>River Stars</h2><a href="/river">Read</a></article>
                </body></html>
            """.trimIndent(),
        )

        val candidate = CustomSourceSelectorAnalyzer.analyze(document)
            .first { it.selector == "article.manga-card" }

        candidate.tagName shouldBe "article"
        candidate.matchCount shouldBe 2
        candidate.sampleText shouldBe "Moon Garden Read"
    }

    @Test
    fun `ignores unsafe class identifiers and bounds suggestions`() {
        val document = Jsoup.parse(
            "<body>" + (0..120).joinToString("") { "<div class='card-$it'>Sample $it</div>" } +
                "<div class='unsafe:has'>Do not suggest this class</div></body>",
        )

        val candidates = CustomSourceSelectorAnalyzer.analyze(document)

        candidates.size shouldBe 80
        candidates.any { it.selector.contains(":has") } shouldBe false
        candidates.all { it.selector.length <= CustomSourceConfig.MAX_SELECTOR_LENGTH } shouldBe true
        candidates.map { it.selector }.distinct().size shouldBe candidates.size
    }

    @Test
    fun `does not suggest executable or arbitrary source text as selectors`() {
        val document = Jsoup.parse(
            "<body><div id='catalog'>Manga</div><script id='unsafe' class='remote-script'>alert(1)</script></body>",
        )

        val selectors = CustomSourceSelectorAnalyzer.analyze(document).map { it.selector }
        selectors shouldContain "#catalog"
        selectors.any { "unsafe" in it || "remote-script" in it } shouldBe false
    }
}
