package eu.kanade.tachiyomi.ui.browse.source.custom

import eu.kanade.tachiyomi.source.custom.CustomHtmlSource
import eu.kanade.tachiyomi.source.custom.CustomSourceConfig

/** Validates an import again at commit time, so stale UI state cannot bypass count or identity limits. */
internal fun mergeCustomSourceDefinitions(
    existing: List<CustomSourceConfig>,
    incoming: List<CustomSourceConfig>,
): List<CustomSourceConfig> {
    require(incoming.isNotEmpty()) { "The selected file contains no source definitions." }
    require(existing.size + incoming.size <= CustomSourceConfig.MAX_SOURCE_COUNT) {
        "The source limit is ${CustomSourceConfig.MAX_SOURCE_COUNT} definitions."
    }
    incoming.forEach { definition ->
        val errors = definition.validate()
        require(errors.isEmpty()) { "${definition.name}: ${errors.joinToString()}" }
    }

    val existingIds = existing
        .filter { it.validate().isEmpty() }
        .map { CustomHtmlSource(it).id }
        .toSet()
    val incomingIds = incoming.map { CustomHtmlSource(it).id }
    require(incomingIds.size == incomingIds.toSet().size) { "The import contains duplicate source identities." }
    require(incomingIds.none { it in existingIds }) { "A source with the same name and language already exists." }
    return existing + incoming
}
