package eu.kanade.tachiyomi.source.custom

import org.jsoup.nodes.Document

/** Conservative optional detections for detail, chapter-list, and reader sample pages. */
object CustomSourcePageAnalyzer {
    private const val MIN_DESCRIPTION_LENGTH = 40
    private const val MAX_IMAGE_CANDIDATES = 120
    private val descriptionWords = Regex("description|synopsis|summary|overview|story", RegexOption.IGNORE_CASE)
    private val authorWords = Regex("author|writer", RegexOption.IGNORE_CASE)
    private val artistWords = Regex("artist|illustrator|drawn", RegexOption.IGNORE_CASE)
    private val genreWords = Regex("genre|category|categories|tag", RegexOption.IGNORE_CASE)
    private val pageImageWords = Regex("page|reader|chapter|comic", RegexOption.IGNORE_CASE)
    private val imageAttributes = listOf("src", "data-src", "data-original", "data-lazy-src", "data-url")

    fun analyzeDetails(document: Document): CustomSourceDetailsDetection? {
        val candidates = CustomSourceSelectorAnalyzer.analyze(document)
        val title = candidates
            .asSequence()
            .filter { it.tagName == "h1" && it.sampleText.isNotBlank() }
            .maxByOrNull { it.sampleText.length }
            ?.selector
        val description = semanticField(document, candidates, descriptionWords, MIN_DESCRIPTION_LENGTH)
        val author = semanticField(document, candidates, authorWords, 1)
        val artist = semanticField(document, candidates, artistWords, 1)
        val genre = semanticField(document, candidates, genreWords, 1)

        if (listOfNotNull(title, description, author, artist, genre).isEmpty()) return null
        return CustomSourceDetailsDetection(title, description, author, artist, genre)
    }

    fun analyzeChapterList(document: Document): CustomSourceChapterDetection? =
        CustomSourceAutoAnalyzer.analyze(document)?.let { detection ->
            CustomSourceChapterDetection(
                chapterListSelector = detection.mangaListSelector,
                chapterTitleSelector = detection.mangaTitleSelector,
                chapterUrlSelector = detection.mangaUrlSelector,
                matchingChapters = detection.matchingCards,
            )
        }

    fun analyzeReaderPages(document: Document): CustomSourceReaderPageDetection? {
        val imageCandidates = CustomSourceSelectorAnalyzer.analyze(document)
            .asSequence()
            .filter { it.tagName == "img" && it.matchCount in 1..MAX_IMAGE_CANDIDATES }
            .flatMap { candidate ->
                val matches = runCatching { document.select(candidate.selector).toList() }.getOrNull()
                    ?: return@flatMap emptySequence()
                imageAttributes.asSequence().mapNotNull { attribute ->
                    val withValue = matches.count { image -> isUsableImageValue(image.attr(attribute)) }
                    if (withValue == 0) return@mapNotNull null
                    val semanticScore = if (pageImageWords.containsMatchIn(candidate.selector)) 30 else 0
                    val coverageScore = withValue * 100 / matches.size
                    val attributeScore = imageAttributes.size - imageAttributes.indexOf(attribute)
                    ReaderImageMatch(candidate.selector, attribute, semanticScore + coverageScore + attributeScore)
                }
            }
            .toList()

        val best = imageCandidates.maxByOrNull { it.score } ?: return null
        return CustomSourceReaderPageDetection(best.selector, best.attribute)
    }

    private fun semanticField(
        document: Document,
        candidates: List<CustomSourceSelectorCandidate>,
        keywords: Regex,
        minTextLength: Int,
    ): String? = candidates.asSequence()
        .filter { keywords.containsMatchIn(it.selector) }
        .filter { it.sampleText.length >= minTextLength }
        .filter { candidate -> runCatching { document.select(candidate.selector).isNotEmpty() }.getOrDefault(false) }
        .maxByOrNull { candidate ->
            val keywordScore = keywords.findAll(candidate.selector).count() * 100
            val textScore = (MAX_SEMANTIC_TEXT_LENGTH - candidate.sampleText.length.coerceAtMost(MAX_SEMANTIC_TEXT_LENGTH))
            keywordScore + textScore + if ('.' in candidate.selector || '#' in candidate.selector) 10 else 0
        }
        ?.selector

    private fun isUsableImageValue(value: String): Boolean {
        val normalized = value.trim().lowercase()
        return normalized.isNotEmpty() &&
            !normalized.startsWith("data:") &&
            !normalized.startsWith("javascript:") &&
            !normalized.startsWith("blob:") &&
            !normalized.startsWith('#')
    }

    private data class ReaderImageMatch(
        val selector: String,
        val attribute: String,
        val score: Int,
    )

    private const val MAX_SEMANTIC_TEXT_LENGTH = 400
}

data class CustomSourceDetailsDetection(
    val detailTitleSelector: String?,
    val descriptionSelector: String?,
    val authorSelector: String?,
    val artistSelector: String?,
    val genreSelector: String?,
) {
    val detectedFieldCount: Int
        get() = listOfNotNull(detailTitleSelector, descriptionSelector, authorSelector, artistSelector, genreSelector).size
}

data class CustomSourceChapterDetection(
    val chapterListSelector: String,
    val chapterTitleSelector: String,
    val chapterUrlSelector: String,
    val matchingChapters: Int,
)

data class CustomSourceReaderPageDetection(
    val pageImageSelector: String,
    val pageImageAttribute: String,
)
