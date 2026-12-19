package eu.kanade.tachiyomi.data.track.kitsu.dto

import kotlinx.serialization.Serializable

@Serializable
data class KitsuDiscoveryResponse(
    val data: List<KitsuDiscoveryManga> = emptyList(),
    val links: KitsuDiscoveryLinks? = null,
)

@Serializable
data class KitsuDiscoveryLinks(
    val next: String? = null,
)

@Serializable
data class KitsuDiscoveryManga(
    val id: String,
    val attributes: KitsuDiscoveryAttributes,
)

@Serializable
data class KitsuDiscoveryAttributes(
    val canonicalTitle: String? = null,
    val titles: Map<String, String?> = emptyMap(),
    val abbreviatedTitles: List<String> = emptyList(),
    val synopsis: String? = null,
    val posterImage: KitsuDiscoveryPoster? = null,
    val averageRating: String? = null,
    val popularityRank: Int? = null,
    val chapterCount: Long? = null,
    val subtype: String? = null,
    val status: String? = null,
    val startDate: String? = null,
    val slug: String? = null,
)

@Serializable
data class KitsuDiscoveryPoster(
    val original: String? = null,
    val large: String? = null,
)
