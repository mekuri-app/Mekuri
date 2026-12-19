package eu.kanade.tachiyomi.data.track.anilist.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ALDiscoveryResponse(
    val data: ALDiscoveryData,
)

@Serializable
data class ALDiscoveryData(
    @SerialName("Page")
    val page: ALDiscoveryPage,
)

@Serializable
data class ALDiscoveryPage(
    val pageInfo: ALDiscoveryPageInfo,
    val media: List<ALDiscoveryMedia>,
)

@Serializable
data class ALDiscoveryPageInfo(
    val hasNextPage: Boolean,
)

@Serializable
data class ALDiscoveryMedia(
    val id: Long,
    val title: ALDiscoveryTitle,
    val synonyms: List<String> = emptyList(),
    val coverImage: ALDiscoveryCover,
    val description: String? = null,
    val format: String? = null,
    val status: String? = null,
    val startDate: ALFuzzyDate? = null,
    val chapters: Long? = null,
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val genres: List<String> = emptyList(),
    val staff: ALStaff,
)

@Serializable
data class ALDiscoveryTitle(
    val userPreferred: String,
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
)

@Serializable
data class ALDiscoveryCover(
    val large: String? = null,
    val extraLarge: String? = null,
)
