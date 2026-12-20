package eu.kanade.tachiyomi.ui.browse.trackersearch

import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.tachiyomi.data.track.Tracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/** Query enabled tracking catalogs concurrently while isolating ordinary provider failures. */
internal suspend fun searchTrackerCatalogs(
    providers: List<Pair<String, Tracker>>,
    query: String,
    myAnimeListLoggedIn: Boolean,
    onProviderError: (Tracker, Exception) -> Unit = { tracker, error ->
        tracker.logcat(LogPriority.WARN, error) { "Tracker catalog search failed for ${tracker.name}" }
    },
): List<TrackerCatalogResult> = coroutineScope {
    providers.map { (provider, tracker) ->
        async(Dispatchers.IO) {
            if (provider == DiscoveryProvider.MY_ANIME_LIST.id && !myAnimeListLoggedIn) {
                TrackerCatalogResult(
                    tracker = tracker,
                    matches = emptyList(),
                    failed = false,
                    needsLogin = true,
                )
            } else {
                try {
                    TrackerCatalogResult(tracker, tracker.search(query), failed = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onProviderError(tracker, e)
                    TrackerCatalogResult(tracker, emptyList(), failed = true)
                }
            }
        }
    }.awaitAll()
}
