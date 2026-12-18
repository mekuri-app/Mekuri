package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * Search catalogs exposed by installed reading-source extensions for trackers backed by those sources.
 * Each source is isolated so one unavailable server does not hide results from other configured servers.
 */
internal suspend fun searchTrackSourceCatalogs(
    sources: List<HttpSource>,
    trackerId: Long,
    query: String,
): List<TrackSearch> {
    val normalizedQuery = query.normalizeTrackSearchQuery()
    if (normalizedQuery.isBlank()) return emptyList()

    return sources.distinctBy { it.id }
        .flatMap { source ->
            try {
                source.getSearchManga(1, normalizedQuery, source.getFilterList())
                    .mangas
                    .asSequence()
                    .filter { it.url.isNotBlank() && it.title.isNotBlank() }
                    .take(MAX_TRACK_SEARCH_RESULTS_PER_SOURCE)
                    .map { manga ->
                        TrackSearch.create(trackerId).apply {
                            title = manga.title
                            tracking_url = manga.url.toAbsoluteSourceUrl(source.baseUrl)
                            cover_url = manga.thumbnail_url.orEmpty()
                            summary = manga.description.orEmpty()
                        }
                    }
                    .toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Tracker catalog search failed for source ${source.id}" }
                emptyList()
            }
        }
        .distinctBy { it.tracking_url }
}

internal fun String.normalizeTrackSearchQuery(): String = trim().take(MAX_TRACK_SEARCH_QUERY_LENGTH)

internal fun String.toAbsoluteSourceUrl(baseUrl: String): String =
    if (startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)) {
        this
    } else {
        "${baseUrl.trimEnd('/')}/${trimStart('/')}"
    }

private const val MAX_TRACK_SEARCH_QUERY_LENGTH = 200
private const val MAX_TRACK_SEARCH_RESULTS_PER_SOURCE = 50
