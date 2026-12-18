package eu.kanade.tachiyomi.source.custom

import io.kotest.matchers.shouldBe
import org.jsoup.Jsoup
import org.junit.jupiter.api.Test

class CustomSourceVisualPreviewTest {

    @Test
    fun `renders an inert preview without site code or remote resources`() {
        val document = Jsoup.parse(
            """
                <html>
                  <head>
                    <script>window.stolen = true</script>
                    <link rel="stylesheet" href="https://tracker.example/style.css">
                    <meta http-equiv="refresh" content="0;url=https://tracker.example">
                  </head>
                  <body>
                    <article id="mekuri-selector-root" class="manga-card" onclick="steal()" style="background:url(https://tracker.example/a)">
                      <h2>Quiet Moon</h2>
                      <a href="javascript:steal()">Read</a>
                      <img src="https://tracker.example/cover.jpg" onerror="steal()" alt="Cover">
                      <p id="MekuriSelector">Bridge-name collision</p>
                      <iframe src="https://tracker.example/frame"></iframe>
                    </article>
                  </body>
                </html>
            """.trimIndent(),
        )

        val preview = CustomSourceVisualPreview.render(document)
        val parsedPreview = Jsoup.parse(preview)

        preview.contains("window.stolen") shouldBe false
        preview.contains("steal()") shouldBe false
        preview.contains("tracker.example") shouldBe false
        preview.contains("connect-src 'none'") shouldBe true
        preview.contains("img-src 'none'") shouldBe true
        parsedPreview.select("script").size shouldBe 1
        parsedPreview.select(
            "iframe, link, meta[http-equiv=refresh], img[src], a[href], [onclick], [onerror], [style]",
        ).isEmpty() shouldBe true
        parsedPreview.select("#mekuri-selector-root").size shouldBe 1
        parsedPreview.select("#MekuriSelector").size shouldBe 0
        parsedPreview.select(".manga-card h2").text() shouldBe "Quiet Moon"
    }
}
