package eu.kanade.tachiyomi.source.custom

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Turns an already-fetched page into bounded, inert CSS selector suggestions. Suggestions are built
 * only from tag names and restricted identifier characters; remote page content is never executed.
 */
object CustomSourceSelectorAnalyzer {
    private const val MAX_ELEMENTS = 300
    private const val MAX_CANDIDATES = 80
    private const val MAX_SELECTOR_CHECKS = MAX_CANDIDATES * 2
    private const val MAX_SAMPLE_TEXT = 120
    private val safeIdentifier = Regex("^[A-Za-z_-][A-Za-z0-9_-]{0,63}$")
    private val interestingTags = setOf("article", "li", "a", "img", "h1", "h2", "h3", "section", "div")
    private val excludedTags = setOf("script", "style", "noscript", "template", "iframe", "object", "embed", "svg", "math")

    fun analyze(document: Document): List<CustomSourceSelectorCandidate> {
        val selectorOwners = linkedMapOf<String, Element>()
        document.getAllElements()
            .asSequence()
            .filter { it.tagName() !in excludedTags }
            .filter { it.tagName() in interestingTags || it.hasAttr("class") || it.hasAttr("id") }
            .take(MAX_ELEMENTS)
            .forEach { element ->
                if (selectorOwners.size < MAX_SELECTOR_CHECKS) {
                    selectorsFor(element)
                        .filter { it.length <= CustomSourceConfig.MAX_SELECTOR_LENGTH }
                        .forEach { selectorOwners.putIfAbsent(it, element) }
                }
            }

        return selectorOwners.mapNotNull { (selector, element) ->
            val matches = runCatching { document.select(selector) }.getOrNull() ?: return@mapNotNull null
            if (matches.isEmpty()) return@mapNotNull null
            CustomSourceSelectorCandidate(
                selector = selector,
                tagName = element.tagName(),
                matchCount = matches.size,
                sampleText = element.sampleText(),
            )
        }
            .sortedWith(compareByDescending<CustomSourceSelectorCandidate> { it.matchCount > 1 }.thenBy { it.selector })
            .take(MAX_CANDIDATES)
    }

    private fun selectorsFor(element: Element): List<String> = buildList {
        val tag = element.tagName()
        if (tag in interestingTags) add(tag)
        element.id().takeIf(safeIdentifier::matches)?.let { add("#$it") }
        element.classNames()
            .asSequence()
            .filter(safeIdentifier::matches)
            .take(3)
            .forEach { className ->
                add("$tag.$className")
            }
    }

    private fun Element.sampleText(): String {
        val directText = buildList {
            val ownText = ownText()
            if (ownText.isNotBlank()) add(ownText)
            children().take(6).forEach { child ->
                val childText = child.ownText()
                if (childText.isNotBlank()) add(childText)
            }
        }.joinToString(" ")
        return directText.ifBlank { attr("alt").ifBlank { attr("title").ifBlank { attr("href") } } }
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_SAMPLE_TEXT)
    }
}

data class CustomSourceSelectorCandidate(
    val selector: String,
    val tagName: String,
    val matchCount: Int,
    val sampleText: String,
)
