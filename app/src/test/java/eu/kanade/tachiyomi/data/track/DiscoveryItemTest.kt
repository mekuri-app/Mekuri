package eu.kanade.tachiyomi.data.track

import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryItem
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryProviderHit
import eu.kanade.tachiyomi.data.track.anilist.unifyDiscoveryItems
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DiscoveryItemTest {

    @Test
    fun `unifies equivalent provider titles and merges source-search metadata`() {
        val hits = listOf(
            hit(
                DiscoveryProvider.KITSU,
                20L,
                "Solo-Leveling",
                listOf("Ore dake Level Up na Ken"),
                listOf("Action"),
                listOf("Other Author"),
            ),
            hit(
                DiscoveryProvider.ANILIST,
                10L,
                "Solo Leveling",
                listOf("Solo Leveling: Side Story"),
                listOf("Action", "Fantasy"),
                listOf("Preferred Author"),
            ),
        )

        val unified = unifyDiscoveryItems(hits, preferredProviderId = DiscoveryProvider.ANILIST.id).single()

        unified.item.manga.title shouldBe "Solo Leveling"
        unified.providers shouldBe listOf(DiscoveryProvider.ANILIST, DiscoveryProvider.KITSU)
        unified.alternativeTitles shouldBe listOf(
            "Solo Leveling: Side Story",
            "Solo-Leveling",
            "Ore dake Level Up na Ken",
        )
        unified.genres shouldBe listOf("Action", "Fantasy")
        unified.authors shouldBe listOf("Preferred Author", "Other Author")
        unified.stableKey shouldBe "title:sololeveling:${unified.item.stableKey}"
    }

    @Test
    fun `keeps same-provider records distinct while listing a provider only once`() {
        val unified = unifyDiscoveryItems(
            listOf(
                hit(DiscoveryProvider.ANILIST, 1L, "Same title"),
                hit(DiscoveryProvider.ANILIST, 2L, "Same title"),
                hit(DiscoveryProvider.KITSU, 3L, "Same Title"),
            ),
            preferredProviderId = DiscoveryProvider.ANILIST.id,
        )

        unified.size shouldBe 2
        unified.first().providers shouldBe listOf(DiscoveryProvider.ANILIST, DiscoveryProvider.KITSU)
        unified.last().providers shouldBe listOf(DiscoveryProvider.ANILIST)
    }

    @Test
    fun `does not merge unrelated punctuation-only titles`() {
        val unified = unifyDiscoveryItems(
            listOf(
                hit(DiscoveryProvider.ANILIST, 1L, "!!!"),
                hit(DiscoveryProvider.KITSU, 2L, "???"),
            ),
            preferredProviderId = DiscoveryProvider.ANILIST.id,
        )

        unified.map { it.item.manga.title } shouldBe listOf("!!!", "???")
    }

    private fun hit(
        provider: DiscoveryProvider,
        remoteId: Long,
        title: String,
        aliases: List<String> = emptyList(),
        genres: List<String> = emptyList(),
        authors: List<String> = emptyList(),
    ) = DiscoveryProviderHit(
        provider = provider,
        item = DiscoveryItem(
            manga = TrackSearch.create(remoteId).apply {
                this.remote_id = remoteId
                this.title = title
                this.authors = authors
            },
            alternativeTitles = aliases,
            genres = genres,
            popularity = 0,
        ),
    )
}
