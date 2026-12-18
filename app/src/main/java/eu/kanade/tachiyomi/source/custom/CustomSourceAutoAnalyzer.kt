package eu.kanade.tachiyomi.source.custom

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Conservative catalog-only detection. Uncertain detail/chapter/page selectors remain manual. */
object CustomSourceAutoAnalyzer {
    private const val MIN_MATCHING_CARDS = 2
    private const val MAX_MATCHING_CARDS = 60
    private val safeIdentifier = Regex("^[A-Za-z_-][A-Za-z0-9_-]{0,63}$")
    private val cardTags = setOf("article", "li", "section", "div")
    private val titleTags = setOf("h1", "h2", "h3", "h4", "h5", "h6", "a", "span", "strong")
    private val imageAttributes = listOf("src", "data-src", "data-original", "data-lazy-src", "data-url")
    private val catalogWords = Regex("manga|comic|book|series|entry|result|card|item", RegexOption.IGNORE_CASE)

    fun analyze(document: Document): CustomSourceAutoDetection? {
        val cardCandidates = CustomSourceSelectorAnalyzer.analyze(document)
            .asSequence()
            .filter { it.tagName in cardTags && it.matchCount in MIN_MATCHING_CARDS..MAX_MATCHING_CARDS }
            .mapNotNull { candidate ->
                val cards = runCatching { document.select(candidate.selector).toList() }.getOrNull()
                    ?: return@mapNotNull null
                if (cards.size !in MIN_MATCHING_CARDS..MAX_MATCHING_CARDS) return@mapNotNull null

                val title = detectTitle(cards) ?: return@mapNotNull null
                val url = detectUrl(cards, title.selector) ?: return@mapNotNull null
                val cover = detectCover(cards)
                val nextPageSelector = detectNextPage(document)
                val semanticScore = if (catalogWords.containsMatchIn(candidate.selector)) 25 else 0
                val tagScore = when (candidate.tagName) {
                    "article" -> 20
                    "li" -> 15
                    "section" -> 10
                    else -> 0
                }
                val cardCountScore = if (cards.size in 3..30) 10 else 0
                val classScore = if ('.' in candidate.selector) 10 else 0
                val optionalFieldScore = (if (cover != null) 5 else 0) + (if (nextPageSelector != null) 5 else 0)

                ScoredDetection(
                    detection = CustomSourceAutoDetection(
                        mangaListSelector = candidate.selector,
                        mangaTitleSelector = title.selector,
                        mangaUrlSelector = url,
                        mangaCoverSelector = cover?.selector,
                        mangaCoverAttribute = cover?.attribute,
                        nextPageSelector = nextPageSelector,
                        matchingCards = cards.size,
                    ),
                    score = semanticScore + tagScore + cardCountScore + classScore + optionalFieldScore,
                )
            }
            .toList()

        return cardCandidates.maxByOrNull { it.score }?.detection
    }

    private fun detectTitle(cards: List<Element>): SelectorMatch? {
        val firstCard = cards.first()
        val selectors = firstCard.select(titleTags.joinToString(","))
            .filter { it.text().trim().length in 1..MAX_TITLE_TEXT_LENGTH }
            .flatMap(::selectorOptions)
            .distinct()

        return selectors.mapNotNull { selector ->
            val matches = cards.mapNotNull { card -> selectFirstSafely(card, selector) }
            val coverage = matches.size.toFloat() / cards.size
            if (coverage < MIN_FIELD_COVERAGE) return@mapNotNull null
            val first = matches.firstOrNull() ?: return@mapNotNull null
            val tagScore = when (first.tagName()) {
                "h1" -> 40
                "h2" -> 35
                "h3" -> 30
                "h4", "h5", "h6" -> 20
                "a" -> 10
                else -> 0
            }
            SelectorMatch(selector, coverage * 100 + tagScore + specificityScore(selector))
        }.maxByOrNull { it.score }
    }

    private fun detectUrl(cards: List<Element>, titleSelector: String): String? {
        val firstCard = cards.first()
        val titleElement = selectFirstSafely(firstCard, titleSelector)
        val selectors = firstCard.select("a[href]")
            .flatMap(::selectorOptions)
            .distinct()

        return selectors.mapNotNull { selector ->
            val matches = cards.mapNotNull { card -> selectFirstSafely(card, selector)?.takeIf { it.hasAttr("href") } }
            val coverage = matches.size.toFloat() / cards.size
            if (coverage < MIN_FIELD_COVERAGE) return@mapNotNull null
            val firstUrlMatch = matches.firstOrNull()
            val titleLinkScore = if (
                titleElement != null && firstUrlMatch != null &&
                    (firstUrlMatch == titleElement || titleElement.parents().any { it == firstUrlMatch })
            ) {
                40
            } else {
                0
            }
            SelectorMatch(selector, coverage * 100 + titleLinkScore + specificityScore(selector))
        }.maxByOrNull { it.score }?.selector
    }

    private fun detectCover(cards: List<Element>): CoverMatch? {
        val firstCard = cards.first()
        val images = firstCard.select("img")
        val selectors = images.flatMap(::selectorOptions).distinct()

        return selectors.flatMap { selector ->
            imageAttributes.mapNotNull { attribute ->
                val matches = cards.mapNotNull { card ->
                    selectFirstSafely(card, selector)?.takeIf { isUsableImageValue(it.attr(attribute)) }
                }
                val coverage = matches.size.toFloat() / cards.size
                if (coverage < MIN_FIELD_COVERAGE) return@mapNotNull null
                val attributeScore = imageAttributes.size - imageAttributes.indexOf(attribute)
                CoverMatch(selector, attribute, coverage * 100 + specificityScore(selector) + attributeScore)
            }
        }.maxByOrNull { it.score }
    }

    private fun detectNextPage(document: Document): String? {
        val links = document.select("a[href]").toList()
        val relNext = links.firstOrNull { "next" in it.attr("rel").lowercase().split(Regex("\\s+")) }
        if (relNext != null) return "a[rel~=next]"

        return links.asSequence()
            .mapNotNull { link ->
                val nextClass = link.classNames().firstOrNull { className ->
                    safeIdentifier.matches(className) &&
                        ("next" in className.lowercase() || "pagination" in className.lowercase())
                } ?: return@mapNotNull null
                "${link.tagName()}.$nextClass"
            }
            .firstOrNull()
    }

    private fun selectorOptions(element: Element): List<String> = buildList {
        add(element.tagName())
        element.classNames()
            .asSequence()
            .filter(safeIdentifier::matches)
            .take(3)
            .forEach { add("${element.tagName()}.$it") }
    }

    private fun selectFirstSafely(element: Element, selector: String): Element? =
        runCatching { element.selectFirst(selector) }.getOrNull()

    private fun isUsableImageValue(value: String): Boolean =
        value.isNotBlank() && !value.startsWith("data:", ignoreCase = true)

    private fun specificityScore(selector: String): Int = if ('.' in selector) 5 else 0

    private data class SelectorMatch(
        val selector: String,
        val score: Float,
    )

    private data class CoverMatch(
        val selector: String,
        val attribute: String,
        val score: Float,
    )

    private data class ScoredDetection(
        val detection: CustomSourceAutoDetection,
        val score: Int,
    )

    private const val MAX_TITLE_TEXT_LENGTH = 180
    private const val MIN_FIELD_COVERAGE = 0.6f
}

data class CustomSourceAutoDetection(
    val mangaListSelector: String,
    val mangaTitleSelector: String,
    val mangaUrlSelector: String,
    val mangaCoverSelector: String?,
    val mangaCoverAttribute: String?,
    val nextPageSelector: String?,
    val matchingCards: Int,
) {
    val detectedSelectorCount: Int
        get() = 3 + listOfNotNull(mangaCoverSelector, nextPageSelector).size
}
