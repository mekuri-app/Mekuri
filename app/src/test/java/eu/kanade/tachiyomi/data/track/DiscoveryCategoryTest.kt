package eu.kanade.tachiyomi.data.track

import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.tachiyomi.data.track.anilist.DiscoveryCategory
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DiscoveryCategoryTest {

    @Test
    fun `AniList exposes its supported catalog categories`() {
        DiscoveryCategory.supportedBy(DiscoveryProvider.ANILIST) shouldBe DiscoveryCategory.entries
    }

    @Test
    fun `provider category choices only expose implemented feeds`() {
        DiscoveryCategory.supportedBy(DiscoveryProvider.MY_ANIME_LIST) shouldBe
            listOf(DiscoveryCategory.POPULAR, DiscoveryCategory.TOP_RATED)
        DiscoveryCategory.supportedBy(DiscoveryProvider.KITSU) shouldBe
            listOf(
                DiscoveryCategory.POPULAR,
                DiscoveryCategory.TOP_RATED,
                DiscoveryCategory.LATEST,
                DiscoveryCategory.RECENTLY_UPDATED,
                DiscoveryCategory.GENRE,
            )
        DiscoveryCategory.supportedBy(DiscoveryProvider.SHIKIMORI) shouldBe
            listOf(DiscoveryCategory.POPULAR, DiscoveryCategory.TOP_RATED)
    }
}
