package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.tachiyomi.source.Source
import java.util.Locale

internal fun matchesAuthorSearchQuery(author: String?, artist: String?, query: String): Boolean {
    val normalizedQuery = query.normalizeAuthorSearchName()
    if (normalizedQuery.isBlank()) return false

    return sequenceOf(author, artist)
        .filterNotNull()
        .any { credit ->
            (sequenceOf(credit) + credit.split(*AUTHOR_NAME_SEPARATORS).asSequence())
                .any { it.normalizeAuthorSearchName() == normalizedQuery }
        }
}

private fun String.normalizeAuthorSearchName(): String =
    lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

private val AUTHOR_NAME_SEPARATORS = charArrayOf(',', ';', '|', '/', '&')

internal fun aliasesForInitialQuery(
    initialQuery: String,
    aliases: List<String>,
    query: String,
): List<String> {
    if (initialQuery.isBlank() || !query.trim().equals(initialQuery, ignoreCase = true)) return emptyList()
    return aliases.filterNot { it.equals(query.trim(), ignoreCase = true) }
}

class GlobalSearchScreenModel(
    initialQuery: String = "",
    initialExtensionFilter: String? = null,
    initialAliases: List<String> = emptyList(),
    initialAuthors: List<String> = emptyList(),
) : SearchScreenModel(State(searchQuery = initialQuery)) {

    private val aliasQuery = initialQuery.trim()
    private val searchAliases = initialAliases
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(3)
    private val searchAuthors = initialAuthors
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(SearchScreenModel.MAX_AUTHOR_SEARCH_QUERIES_PER_SOURCE)

    override fun fallbackSearchQueries(query: String): List<String> =
        aliasesForInitialQuery(aliasQuery, searchAliases, query)

    override fun fallbackAuthorSearchQueries(query: String): List<String> =
        aliasesForInitialQuery(aliasQuery, searchAuthors, query)

    init {
        extensionFilter = initialExtensionFilter
        if (initialQuery.isNotBlank() || !initialExtensionFilter.isNullOrBlank()) {
            if (extensionFilter != null) {
                // we're going to use custom extension filter instead
                setSourceFilter(SourceFilter.All)
            }
            search()
        }

        // KMK -->
        shouldPinnedSourcesHidden()
        // KMK <--
    }

    override fun getEnabledSources(): List<Source> {
        return super.getEnabledSources()
            .filter {
                state.value.sourceFilter != SourceFilter.PinnedOnly || /* KMK --> */ it.isPinned /* KMK <-- */
            }
    }
}
