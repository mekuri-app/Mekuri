package eu.kanade.tachiyomi.ui.browse.trackersearch

import eu.kanade.tachiyomi.data.track.model.TrackSearch
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TrackerCatalogResultTest {

    @Test
    fun `normalizes punctuation and case for cross-provider title grouping`() {
        normalizeCatalogTitle("  Solo-Leveling! ") shouldBe "sololeveling"
    }

    @Test
    fun `retains unicode letters when normalizing titles`() {
        normalizeCatalogTitle("進撃の巨人") shouldBe "進撃の巨人"
    }

    @Test
    fun `does not group unrelated punctuation-only titles under an empty key`() {
        normalizeCatalogTitle("!!!") shouldBe "!!!"
        normalizeCatalogTitle("???") shouldBe "???"
    }

    @Test
    fun `merges equivalent catalog titles and retains useful source-search aliases`() {
        val matches = unifyCatalogMatches(
            listOf(
                hit(providerId = 1, providerName = "AniList", title = "Solo Leveling", remoteId = 101),
                hit(providerId = 1, providerName = "AniList", title = "Solo-Leveling", remoteId = 101),
                hit(providerId = 2, providerName = "Kitsu", title = "SOLO LEVELING", remoteId = 202),
                hit(providerId = 3, providerName = "Shikimori", title = "Another title", remoteId = 303),
            ),
        )

        matches.size shouldBe 2
        val soloLeveling = matches.first { it.preferred.match.title == "Solo Leveling" }
        soloLeveling.providerNames shouldBe listOf("AniList", "Kitsu")
        soloLeveling.alternativeTitles shouldBe listOf("Solo-Leveling")
        soloLeveling.stableKey shouldBe "sololeveling:1:101"
    }

    @Test
    fun `keeps same-provider editions separate and creates collision-free list keys`() {
        val matches = unifyCatalogMatches(
            listOf(
                hit(providerId = 1, providerName = "AniList", title = "Same title", remoteId = 101),
                hit(providerId = 1, providerName = "AniList", title = "Same title", remoteId = 102),
                hit(providerId = 2, providerName = "Kitsu", title = "Same Title", remoteId = 201),
            ),
        )

        matches.size shouldBe 2
        matches.first().providerNames shouldBe listOf("AniList", "Kitsu")
        matches.last().providerNames shouldBe listOf("AniList")
        matches.map { it.stableKey }.distinct().size shouldBe 2
    }

    private fun hit(
        providerId: Long,
        providerName: String,
        title: String,
        remoteId: Long = providerId,
    ): CatalogSearchHit = CatalogSearchHit(
        providerId = providerId,
        providerName = providerName,
        match = TrackSearch.create(providerId).apply {
            this.remote_id = remoteId
            this.title = title
        },
    )
}
