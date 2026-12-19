package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.anilist.dto.ALDiscoveryResponse
import eu.kanade.tachiyomi.data.track.kitsu.dto.KitsuDiscoveryResponse
import eu.kanade.tachiyomi.data.track.myanimelist.dto.MALSearchResult
import eu.kanade.tachiyomi.data.track.shikimori.dto.SMManga
import io.kotest.matchers.shouldBe
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class TrackerDiscoveryDtoTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `AniList discovery accepts media without a start date`() {
        val response = json.decodeFromString<ALDiscoveryResponse>(
            """
                {
                  "data": {
                    "Page": {
                      "pageInfo": { "hasNextPage": false },
                      "media": [{
                        "id": 1,
                        "title": { "userPreferred": "Undated manga" },
                        "coverImage": {},
                        "startDate": null,
                        "staff": { "edges": [] }
                      }]
                    }
                  }
                }
            """.trimIndent(),
        )

        response.data.page.media.single().startDate shouldBe null
    }

    @Test
    fun `Kitsu discovery accepts sparse optional attributes`() {
        val response = json.decodeFromString<KitsuDiscoveryResponse>(
            """
                {
                  "data": [{
                    "id": "42",
                    "attributes": { "canonicalTitle": "Kitsu title" }
                  }],
                  "links": { "next": null }
                }
            """.trimIndent(),
        )

        response.data.single().attributes.canonicalTitle shouldBe "Kitsu title"
        response.data.single().attributes.abbreviatedTitles shouldBe emptyList()
    }

    @Test
    fun `MyAnimeList ranking response preserves paging and manga fields`() {
        val response = json.decodeFromString<MALSearchResult>(
            """
                {
                  "data": [{
                    "node": {
                      "id": 7,
                      "title": "Ranked manga",
                      "num_chapters": 12,
                      "mean": null,
                      "genres": [{"id": 1, "name": "Drama"}],
                      "alternative_titles": {
                        "en": "English manga title",
                        "ja": "日本語タイトル",
                        "synonyms": ["Manga alias"]
                      },
                      "main_picture": {
                        "large": null,
                        "medium": "https://img.example/7.jpg"
                      },
                      "status": "finished",
                      "media_type": "manga",
                      "start_date": null
                    }
                  }],
                  "paging": { "next": null }
                }
            """.trimIndent(),
        )

        response.data.single().node.id shouldBe 7L
        response.data.single().node.mean shouldBe null
        response.data.single().node.genres.single().name shouldBe "Drama"
        response.data.single().node.alternativeTitles?.english shouldBe "English manga title"
        response.data.single().node.alternativeTitles?.japanese shouldBe "日本語タイトル"
        response.data.single().node.alternativeTitles?.synonyms shouldBe listOf("Manga alias")
        response.paging.next shouldBe null
    }

    @Test
    fun `Shikimori discovery response accepts an omitted aired date`() {
        val response = json.decodeFromString<List<SMManga>>(
            """
                [{
                  "id": 8,
                  "name": "Shikimori manga",
                  "chapters": 3,
                  "image": { "preview": "/system/manga/8/preview.jpg" },
                  "score": 7.5,
                  "url": "/mangas/8",
                  "status": "released",
                  "kind": "manga",
                  "russian": "Название",
                  "english": ["English title"],
                  "japanese": ["日本語タイトル"],
                  "synonyms": ["Alias title"],
                  "genres": [{"name": "Action", "russian": "Боевик"}]
                }]
            """.trimIndent(),
        )

        response.single().airedOn shouldBe null
        response.single().russian shouldBe "Название"
        response.single().english shouldBe listOf("English title")
        response.single().japanese shouldBe listOf("日本語タイトル")
        response.single().synonyms shouldBe listOf("Alias title")
        response.single().genres.single().russian shouldBe "Боевик"
        response.single().id shouldBe 8L
    }
}
