package eu.kanade.tachiyomi.data.track.anilist

import eu.kanade.domain.ui.model.DiscoveryProvider
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import java.util.Locale

/** A tracker catalog result plus the metadata used by discovery and source matching. */
data class DiscoveryItem(
    val manga: TrackSearch,
    val alternativeTitles: List<String>,
    val genres: List<String>,
    val popularity: Int,
) {
    val stableKey: String
        get() = "${manga.tracker_id}:${manga.remote_id}"
}

data class DiscoveryPage(
    val items: List<DiscoveryItem>,
    val hasNextPage: Boolean,
)

internal data class DiscoveryProviderHit(
    val provider: DiscoveryProvider,
    val item: DiscoveryItem,
)

internal data class UnifiedDiscoveryItem(
    val item: DiscoveryItem,
    val providers: List<DiscoveryProvider>,
    val alternativeTitles: List<String>,
    val genres: List<String>,
    val authors: List<String>,
    val artists: List<String>,
) {
    val stableKey: String
        get() = if (providers.size > 1) {
            "title:${normalizeDiscoveryTitle(item.manga.title)}:${item.stableKey}"
        } else {
            item.stableKey
        }
}

/** Group equivalent provider titles, preferring the configured provider's entry and merging metadata. */
internal fun unifyDiscoveryItems(
    hits: List<DiscoveryProviderHit>,
    preferredProviderId: String,
): List<UnifiedDiscoveryItem> {
    val orderedHits = hits
        .filter { it.item.manga.title.isNotBlank() }
        .sortedBy { if (it.provider.id == preferredProviderId) 0 else 1 }
    val groups = linkedMapOf<String, MutableList<MutableList<DiscoveryProviderHit>>>()
    orderedHits.forEach { hit ->
        val titleGroups = groups.getOrPut(normalizeDiscoveryTitle(hit.item.manga.title)) { mutableListOf() }
        val compatibleGroup = titleGroups.firstOrNull { group -> group.none { it.provider == hit.provider } }
        if (compatibleGroup == null) {
            titleGroups += mutableListOf(hit)
        } else {
            compatibleGroup += hit
        }
    }
    return groups.values.flatten().map { matchingEntries ->
        val preferred = matchingEntries.first()
        val aliases = matchingEntries
            .flatMap { hit -> listOf(hit.item.manga.title) + hit.item.alternativeTitles }
            .map(String::trim)
            .filter(String::isNotBlank)
            .filterNot { it.equals(preferred.item.manga.title, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_ALTERNATIVE_TITLES)
        UnifiedDiscoveryItem(
            item = preferred.item,
            providers = matchingEntries.map(DiscoveryProviderHit::provider).distinct(),
            alternativeTitles = aliases,
            genres = matchingEntries.flatMap { it.item.genres }.distinct(),
            authors = matchingEntries.flatMap { it.item.manga.authors }.distinct(),
            artists = matchingEntries.flatMap { it.item.manga.artists }.distinct(),
        )
    }
}

internal fun normalizeDiscoveryTitle(title: String): String {
    val normalized = title.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    return normalized.ifBlank { title.trim().lowercase(Locale.ROOT) }
}

private const val MAX_ALTERNATIVE_TITLES = 6
