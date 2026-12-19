package eu.kanade.tachiyomi.ui.browse.trackersearch

import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import java.util.Locale

internal data class TrackerCatalogResult(
    val tracker: Tracker,
    val matches: List<TrackSearch>,
    val failed: Boolean,
    val needsLogin: Boolean = false,
)

internal data class CatalogSearchHit(
    val providerId: Long,
    val providerName: String,
    val match: TrackSearch,
)

internal data class UnifiedCatalogMatch(
    val preferred: CatalogSearchHit,
    val providerNames: List<String>,
    val alternativeTitles: List<String>,
) {
    val stableKey: String
        get() = "${normalizeCatalogTitle(preferred.match.title)}:${preferred.providerId}:${preferred.match.remote_id}"
}

/** Merge title-equivalent results across providers without collapsing separate entries in one catalog. */
internal fun unifyCatalogMatches(hits: List<CatalogSearchHit>): List<UnifiedCatalogMatch> {
    val titleGroups = linkedMapOf<String, MutableList<MutableList<CatalogSearchHit>>>()
    hits.asSequence()
        .filter { it.match.title.isNotBlank() }
        .forEach { hit ->
            val groups = titleGroups.getOrPut(normalizeCatalogTitle(hit.match.title)) { mutableListOf() }
            val sameEntry = groups.firstOrNull { group ->
                group.any { existing ->
                    existing.providerId == hit.providerId &&
                        existing.match.remote_id == hit.match.remote_id
                }
            }
            if (sameEntry != null) {
                sameEntry += hit
                return@forEach
            }
            val compatibleGroup = groups.firstOrNull { group -> group.none { it.providerId == hit.providerId } }
            if (compatibleGroup == null) {
                groups += mutableListOf(hit)
            } else {
                compatibleGroup += hit
            }
        }

    return titleGroups.values.flatten().map { matchingEntries ->
        val distinctProviders = matchingEntries.distinctBy(CatalogSearchHit::providerId)
        val preferred = distinctProviders.first()
        UnifiedCatalogMatch(
            preferred = preferred,
            providerNames = distinctProviders.map(CatalogSearchHit::providerName).distinct(),
            alternativeTitles = matchingEntries
                .map { it.match.title.trim() }
                .filterNot { it.equals(preferred.match.title, ignoreCase = true) }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .take(3),
        )
    }
}

internal fun normalizeCatalogTitle(title: String): String {
    val normalized = title.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    // Avoid collapsing unrelated punctuation-only titles into a single empty-key group.
    return normalized.ifBlank { title.trim().lowercase(Locale.ROOT) }
}
