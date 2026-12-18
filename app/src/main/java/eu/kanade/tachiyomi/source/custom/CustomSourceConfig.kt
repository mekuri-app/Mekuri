package eu.kanade.tachiyomi.source.custom

import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale

/**
 * A declarative HTML source definition. It contains URLs and CSS selectors only; it cannot contain
 * or execute Kotlin, JavaScript, extension bytecode, or injected request interceptors.
 */
@Serializable
data class CustomSourceConfig(
    val name: String,
    val lang: String,
    val baseUrl: String,
    val popularPath: String,
    val searchPath: String,
    val latestPath: String = "",
    val mangaListSelector: String,
    val mangaTitleSelector: String,
    val mangaUrlSelector: String,
    val mangaCoverSelector: String = "",
    val mangaCoverAttribute: String = "src",
    val nextPageSelector: String = "",
    val detailTitleSelector: String = "h1",
    val descriptionSelector: String = "",
    val authorSelector: String = "",
    val artistSelector: String = "",
    val genreSelector: String = "",
    val chapterListSelector: String,
    val chapterTitleSelector: String,
    val chapterUrlSelector: String,
    val pageImageSelector: String,
    val pageImageAttribute: String = "src",
    val allowedImageHosts: Set<String> = emptySet(),
    val enabled: Boolean = true,
) {
    val canonicalBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')

    val baseHost: String
        get() = URI(canonicalBaseUrl).host.lowercase(Locale.ROOT)

    val permittedHosts: Set<String>
        get() = (allowedImageHosts + baseHost).map { it.trim().lowercase(Locale.ROOT) }.toSet()

    fun validate(): List<String> = buildList {
        if (name.trim().isEmpty() || name.length > MAX_NAME_LENGTH || name.any(Char::isISOControl)) {
            add("Source name must be 1–$MAX_NAME_LENGTH printable characters.")
        }
        if (!LANGUAGE_PATTERN.matches(lang)) add("Language must be a two-letter lowercase code.")
        if (popularPath.isBlank()) add("Popular path is required.")
        if (searchPath.isBlank()) add("Search path is required.")
        if (baseUrl.length > MAX_BASE_URL_LENGTH) add("Base URL exceeds the $MAX_BASE_URL_LENGTH character limit.")
        if (allowedImageHosts.size > MAX_ALLOWED_IMAGE_HOSTS) {
            add("At most $MAX_ALLOWED_IMAGE_HOSTS additional image hosts are allowed.")
        }

        val base = runCatching { URI(canonicalBaseUrl) }.getOrNull()
        if (
            base == null ||
            base.scheme != "https" ||
            base.host.isNullOrBlank() ||
            base.host.length > MAX_HOST_LENGTH ||
            (!base.rawPath.isNullOrEmpty() && base.rawPath != "/") ||
            base.rawUserInfo != null ||
            base.rawQuery != null ||
            base.rawFragment != null ||
            base.port !in listOf(-1, 443) ||
            base.host.contains(':') ||
            base.host.count { it == '.' } < 1 ||
            IPV4_PATTERN.matches(base.host) ||
            base.host.endsWith(".local", ignoreCase = true) ||
            base.host.endsWith(".internal", ignoreCase = true) ||
            base.host.endsWith(".test", ignoreCase = true) ||
            base.host == "localhost" ||
            base.host.endsWith(".localhost", ignoreCase = true)
        ) {
            add("Base URL must be an HTTPS origin on a public DNS hostname, with no credentials, query, or fragment.")
        }

        (allowedImageHosts + listOfNotNull(base?.host)).forEach { host ->
            if (
                host.length > MAX_HOST_LENGTH ||
                !HOST_PATTERN.matches(host.lowercase(Locale.ROOT)) ||
                IPV4_PATTERN.matches(host) ||
                host.endsWith(".local", true) ||
                host.endsWith(".internal", true) ||
                host.endsWith(".test", true) ||
                host.endsWith(".localhost", true)
            ) {
                add("Image host '$host' is not a valid public DNS hostname.")
            }
        }

        listOf("popular" to popularPath, "search" to searchPath, "latest" to latestPath)
            .filter { it.second.isNotBlank() }
            .forEach { (label, path) ->
                if (!isSafePathTemplate(path)) add("The $label path must be a same-origin path template.")
            }

        listOf(
            "manga list" to mangaListSelector,
            "manga title" to mangaTitleSelector,
            "manga URL" to mangaUrlSelector,
            "chapter list" to chapterListSelector,
            "chapter title" to chapterTitleSelector,
            "chapter URL" to chapterUrlSelector,
            "page image" to pageImageSelector,
        ).forEach { (label, selector) ->
            if (!isSafeSelector(selector)) add("The $label selector is empty or uses unsupported/unsafe syntax.")
        }

        listOf(
            "cover" to mangaCoverSelector,
            "next page" to nextPageSelector,
            "detail title" to detailTitleSelector,
            "description" to descriptionSelector,
            "author" to authorSelector,
            "artist" to artistSelector,
            "genre" to genreSelector,
        ).filter { it.second.isNotBlank() }.forEach { (label, selector) ->
            if (!isSafeSelector(selector)) add("The $label selector uses unsupported/unsafe syntax.")
        }

        if (!SAFE_ATTRIBUTE_PATTERN.matches(mangaCoverAttribute)) add("Cover attribute must be a simple HTML attribute name.")
        if (!SAFE_ATTRIBUTE_PATTERN.matches(pageImageAttribute)) add("Page image attribute must be a simple HTML attribute name.")
    }

    private fun isSafePathTemplate(path: String): Boolean {
        if (path.length > MAX_PATH_LENGTH || path.any(Char::isISOControl)) return false
        if (!path.startsWith('/') || path.startsWith("//") || path.contains('\\')) return false
        if (path.contains("://") || path.contains("@")) return false
        val pathWithoutPlaceholders = path.replace("{page}", "").replace("{query}", "")
        if (pathWithoutPlaceholders.any { it == '{' || it == '}' }) return false
        return runCatching {
            val replaced = path.replace("{page}", "1").replace("{query}", "query")
            val resolved = URI(canonicalBaseUrl).resolve(replaced)
            resolved.scheme == "https" && resolved.host.equals(baseHost, ignoreCase = true) && resolved.port in listOf(-1, 443)
        }.getOrDefault(false)
    }

    private fun isSafeSelector(selector: String): Boolean {
        if (selector.isBlank() || selector.length > MAX_SELECTOR_LENGTH || selector.any(Char::isISOControl)) return false
        val forbidden = listOf(":has(", ":contains(", ":matches(", ":matchesown(", "url(", "{")
        if (forbidden.any { selector.contains(it, ignoreCase = true) }) return false
        return selector.count { it == ',' } < MAX_SELECTOR_GROUPS
    }

    companion object {
        const val MAX_NAME_LENGTH = 80
        const val MAX_BASE_URL_LENGTH = 270
        const val MAX_HOST_LENGTH = 253
        const val MAX_ALLOWED_IMAGE_HOSTS = 8
        const val MAX_SOURCE_COUNT = 30
        const val MAX_DEFINITIONS_JSON_CHARS = 1 * 1024 * 1024
        const val MAX_PATH_LENGTH = 512
        const val MAX_SELECTOR_LENGTH = 180
        const val MAX_SELECTOR_GROUPS = 8

        private val LANGUAGE_PATTERN = Regex("^[a-z]{2}$")
        private val IPV4_PATTERN = Regex("^[0-9.]+$")
        private val HOST_PATTERN = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$")
        private val SAFE_ATTRIBUTE_PATTERN = Regex("^[A-Za-z_:][A-Za-z0-9_.:-]{0,63}$")
    }
}
