package eu.kanade.tachiyomi.data.track.anilist

import eu.kanade.domain.ui.model.DiscoveryProvider

/** Catalog categories are limited to feeds supported by each provider's public API. */
enum class DiscoveryCategory(
    val anilistSort: String,
    val minimumScore: Int? = null,
    val maximumPopularity: Int? = null,
) {
    TRENDING("TRENDING_DESC"),
    POPULAR("POPULARITY_DESC"),
    TOP_RATED("SCORE_DESC"),
    LATEST("START_DATE_DESC"),
    RECENTLY_UPDATED("UPDATED_AT_DESC"),
    HIDDEN_GEMS("SCORE_DESC", minimumScore = 70, maximumPopularity = 30000),
    GENRE("POPULARITY_DESC"),
    ;

    companion object {
        fun supportedAcrossProviders(): List<DiscoveryCategory> = listOf(POPULAR, TOP_RATED)

        fun supportedBy(provider: DiscoveryProvider): List<DiscoveryCategory> = when (provider) {
            DiscoveryProvider.ANILIST -> entries
            DiscoveryProvider.MY_ANIME_LIST -> listOf(POPULAR, TOP_RATED)
            DiscoveryProvider.KITSU -> listOf(POPULAR, TOP_RATED, LATEST, RECENTLY_UPDATED, GENRE)
            DiscoveryProvider.SHIKIMORI -> listOf(POPULAR, TOP_RATED)
        }
    }
}
