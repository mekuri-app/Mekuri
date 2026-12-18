package eu.kanade.tachiyomi.data.track

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TrackSourceSearchTest {

    @Test
    fun `normalizes tracker search query and enforces safe length`() {
        "  a title  ".normalizeTrackSearchQuery() shouldBe "a title"
        "   ".normalizeTrackSearchQuery() shouldBe ""
        "x".repeat(250).normalizeTrackSearchQuery().length shouldBe 200
    }

    @Test
    fun `resolves relative search result URLs against source base URL`() {
        "/manga/title".toAbsoluteSourceUrl("https://reader.example/") shouldBe "https://reader.example/manga/title"
        "manga/title".toAbsoluteSourceUrl("https://reader.example") shouldBe "https://reader.example/manga/title"
    }

    @Test
    fun `keeps absolute result URLs unchanged`() {
        "https://reader.example/manga/title".toAbsoluteSourceUrl("https://other.example") shouldBe
            "https://reader.example/manga/title"
    }
}
