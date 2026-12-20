package eu.kanade.tachiyomi.ui.browse.trackersearch

import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.tachiyomi.data.track.Tracker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class TrackerCatalogSearchTest {

    @Test
    fun `one provider failure does not discard successful provider results`() = runBlocking {
        val working = mockk<Tracker>(relaxed = true)
        every { working.name } returns "AniList"
        coEvery { working.search("berserk") } returns emptyList()

        val unavailable = mockk<Tracker>(relaxed = true)
        every { unavailable.name } returns "Kitsu"
        coEvery { unavailable.search("berserk") } throws IllegalStateException("temporarily unavailable")

        val results = searchTrackerCatalogs(
            providers = listOf("anilist" to working, "kitsu" to unavailable),
            query = "berserk",
            myAnimeListLoggedIn = false,
            onProviderError = { _, _ -> },
        )

        results.map { it.failed } shouldBe listOf(false, true)
        results.map { it.tracker.name } shouldBe listOf("AniList", "Kitsu")
        coVerify(exactly = 1) { working.search("berserk") }
        coVerify(exactly = 1) { unavailable.search("berserk") }
    }

    @Test
    fun `unauthenticated MyAnimeList is skipped with an explicit login state`() = runBlocking {
        val myAnimeList = mockk<Tracker>(relaxed = true)

        val result = searchTrackerCatalogs(
            providers = listOf(DiscoveryProvider.MY_ANIME_LIST.id to myAnimeList),
            query = "berserk",
            myAnimeListLoggedIn = false,
        ).single()

        result.needsLogin shouldBe true
        result.failed shouldBe false
        coVerify(exactly = 0) { myAnimeList.search(any()) }
    }

    @Test
    fun `coroutine cancellation is propagated rather than rendered as a provider failure`() {
        val tracker = mockk<Tracker>(relaxed = true)
        coEvery { tracker.search(any()) } throws CancellationException("search superseded")

        shouldThrow<CancellationException> {
            runBlocking {
                searchTrackerCatalogs(
                    providers = listOf("anilist" to tracker),
                    query = "berserk",
                    myAnimeListLoggedIn = false,
                )
            }
        }
    }
}
