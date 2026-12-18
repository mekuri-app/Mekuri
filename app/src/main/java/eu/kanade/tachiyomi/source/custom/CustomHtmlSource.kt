package eu.kanade.tachiyomi.source.custom

import android.net.Uri
import android.os.SystemClock
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.newCachelessCallWithProgress
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Runtime implementation for a user-authored CSS/URL definition. No site-provided code is loaded. */
class CustomHtmlSource(
    private val definition: CustomSourceConfig,
) : HttpSource() {
    override val name: String = definition.name.trim()
    override val lang: String = definition.lang
    override val baseUrl: String = definition.canonicalBaseUrl
    override val supportsLatest: Boolean = definition.latestPath.isNotBlank()
    override val supportsRelatedMangas: Boolean = false

    private val allowedHosts = definition.permittedHosts
    private val requestSlots = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val spacingLock = Mutex()
    private var nextAllowedRequestAt = 0L

    // Build a clean client: inheriting the app client would also inherit its Cloudflare interceptor
    // and underlying cookie jar, which must not be exposed to user-configured arbitrary hosts.
    override val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .dns(Dns { hostname -> resolvePublicHost(hostname) })
            .build()
    }

    /** Fetches a same-origin sample page and returns inert selector suggestions for the source editor. */
    suspend fun analyzeSelectors(url: String): List<CustomSourceSelectorCandidate> =
        withContext(Dispatchers.Default) {
            CustomSourceSelectorAnalyzer.analyze(fetchDocument(url))
        }

    /** Fetches a same-origin page and strips executable code and all remote resources for visual picking. */
    suspend fun fetchVisualPreview(url: String): String =
        withContext(Dispatchers.Default) {
            CustomSourceVisualPreview.render(fetchDocument(url))
        }

    /** Detects the catalog card, title, link, cover, and an unambiguous next-page selector when present. */
    suspend fun autoDetectCatalog(url: String): CustomSourceAutoDetection? =
        withContext(Dispatchers.Default) {
            CustomSourceAutoAnalyzer.analyze(fetchDocument(url))
        }

    /** Detects likely metadata selectors from a user-provided manga detail page. */
    suspend fun autoDetectDetails(url: String): CustomSourceDetailsDetection? =
        withContext(Dispatchers.Default) {
            CustomSourcePageAnalyzer.analyzeDetails(fetchDocument(url))
        }

    /** Detects repeated chapter rows from a user-provided manga detail page. */
    suspend fun autoDetectChapterList(url: String): CustomSourceChapterDetection? =
        withContext(Dispatchers.Default) {
            CustomSourcePageAnalyzer.analyzeChapterList(fetchDocument(url))
        }

    /** Detects page-image selectors and their lazy-load attribute from a user-provided reader page. */
    suspend fun autoDetectReaderPages(url: String): CustomSourceReaderPageDetection? =
        withContext(Dispatchers.Default) {
            CustomSourcePageAnalyzer.analyzeReaderPages(fetchDocument(url))
        }

    override suspend fun getPopularManga(page: Int): MangasPage =
        parseListing(fetchDocument(expandPath(definition.popularPath, page)))

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        check(supportsLatest) { "This custom source does not define a latest-updates path." }
        return parseListing(fetchDocument(expandPath(definition.latestPath, page)))
    }

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        require(query.length <= MAX_QUERY_LENGTH) { "Search query is too long." }
        return parseListing(fetchDocument(expandPath(definition.searchPath, page, query)))
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchDetails && !fetchChapters) return SMangaUpdate(manga, chapters)
        val document = fetchDocument(resolveSourceUrl(manga.url))
        val updatedManga = if (fetchDetails) parseDetails(document, manga) else manga
        val updatedChapters = if (fetchChapters) parseChapters(document) else chapters
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = fetchDocument(resolveSourceUrl(chapter.url))
        return document.select(definition.pageImageSelector)
            .take(MAX_LIST_ITEMS)
            .mapNotNull { element ->
                val imageUrl = element.absUrl(definition.pageImageAttribute).takeIf(String::isNotBlank)
                    ?.let(::resolveImageUrl)
                    ?: return@mapNotNull null
                imageUrl
            }
            .mapIndexed { index, imageUrl -> Page(index, url = imageUrl, imageUrl = imageUrl) }
    }

    override suspend fun getImage(page: Page): okhttp3.Response {
        val imageUrl = page.imageUrl?.let(::resolveImageUrl)
            ?: throw IllegalArgumentException("The custom source returned no image URL.")
        return requestSlots.withPermit {
            awaitRequestSpacing()
            client.newCachelessCallWithProgress(GET(imageUrl, headers), page).awaitSuccess()
        }
    }

    private suspend fun fetchDocument(rawUrl: String): Document {
        val safeUrl = resolveSourceUrl(rawUrl)
        return requestSlots.withPermit {
            awaitRequestSpacing()
            val response = client.newCall(GET(safeUrl, headers)).awaitSuccess()
            response.use { result ->
                val body = result.body ?: error("The source returned an empty response.")
                if (body.contentLength() > MAX_HTML_BYTES) error("The source page exceeds the 5 MB safety limit.")
                withContext(Dispatchers.IO) {
                    val output = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > MAX_HTML_BYTES) error("The source page exceeds the 5 MB safety limit.")
                            output.write(buffer, 0, count)
                        }
                    }
                    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                    Jsoup.parse(ByteArrayInputStream(output.toByteArray()), charset.name(), safeUrl)
                }
            }
        }
    }

    private suspend fun awaitRequestSpacing() {
        spacingLock.withLock {
            val now = SystemClock.elapsedRealtime()
            val waitMillis = (nextAllowedRequestAt - now).coerceAtLeast(0L)
            if (waitMillis > 0) delay(waitMillis)
            nextAllowedRequestAt = SystemClock.elapsedRealtime() + MIN_REQUEST_INTERVAL_MS
        }
    }

    private fun parseListing(document: Document): MangasPage {
        val mangas = document.select(definition.mangaListSelector)
            .take(MAX_LIST_ITEMS)
            .mapNotNull { element ->
                val titleElement = element.selectFirst(definition.mangaTitleSelector) ?: return@mapNotNull null
                val urlElement = element.selectFirst(definition.mangaUrlSelector) ?: return@mapNotNull null
                val title = titleElement.text().trim()
                val mangaUrl = urlElement.absUrl("href").takeIf(String::isNotBlank)
                    ?.let(::resolveSourceUrl)
                    ?.let(::toSourcePath)
                    ?: return@mapNotNull null
                if (title.isBlank()) return@mapNotNull null

                SManga.create().apply {
                    this.title = title.take(MAX_TITLE_LENGTH)
                    url = mangaUrl
                    thumbnail_url = definition.mangaCoverSelector.takeIf(String::isNotBlank)
                        ?.let(element::selectFirst)
                        ?.absUrl(definition.mangaCoverAttribute)
                        ?.takeIf(String::isNotBlank)
                        ?.let { runCatching { resolveImageUrl(it) }.getOrNull() }
                }
            }
        val hasNext = definition.nextPageSelector.isNotBlank() &&
            document.selectFirst(definition.nextPageSelector) != null
        return MangasPage(mangas, hasNext)
    }

    private fun parseDetails(document: Document, manga: SManga): SManga = manga.apply {
        definition.detailTitleSelector.takeIf(String::isNotBlank)
            ?.let(document::selectFirst)
            ?.text()
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { title = it.take(MAX_TITLE_LENGTH) }
        selectText(document, definition.descriptionSelector)?.let { description = it }
        selectText(document, definition.authorSelector)?.let { author = it }
        selectText(document, definition.artistSelector)?.let { artist = it }
        selectText(document, definition.genreSelector)?.let { genre = it }
        initialized = true
    }

    private fun parseChapters(document: Document): List<SChapter> =
        document.select(definition.chapterListSelector)
            .take(MAX_LIST_ITEMS)
            .mapNotNull { element ->
                val titleElement = element.selectFirst(definition.chapterTitleSelector) ?: return@mapNotNull null
                val urlElement = element.selectFirst(definition.chapterUrlSelector) ?: return@mapNotNull null
                val title = titleElement.text().trim()
                val chapterUrl = urlElement.absUrl("href").takeIf(String::isNotBlank)
                    ?.let(::resolveSourceUrl)
                    ?.let(::toSourcePath)
                    ?: return@mapNotNull null
                if (title.isBlank()) return@mapNotNull null
                SChapter.create().apply {
                    name = title.take(MAX_TITLE_LENGTH)
                    url = chapterUrl
                }
            }

    private fun selectText(document: Document, selector: String): String? =
        selector.takeIf(String::isNotBlank)
            ?.let(document::selectFirst)
            ?.text()
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.take(MAX_DESCRIPTION_LENGTH)

    private fun expandPath(template: String, page: Int, query: String = ""): String {
        val expanded = template
            .replace("{page}", page.coerceAtLeast(1).toString())
            .replace("{query}", Uri.encode(query))
        return resolveSourceUrl(expanded)
    }

    private fun resolveSourceUrl(value: String): String = resolveUrl(value, setOf(definition.baseHost))

    private fun resolveImageUrl(value: String): String = resolveUrl(value, allowedHosts)

    private fun resolveUrl(value: String, permitted: Set<String>): String {
        val uri = runCatching { URI(baseUrl).resolve(value.trim()) }.getOrElse {
            throw IllegalArgumentException("The custom source produced an invalid URL.", it)
        }
        val host = uri.host?.lowercase()
        require(
            uri.scheme == "https" && host != null && host in permitted &&
                uri.rawUserInfo == null && uri.port in listOf(-1, 443) &&
                uri.rawFragment == null,
        ) { "The custom source produced a URL outside its HTTPS host allowlist." }
        return uri.toASCIIString()
    }

    private fun toSourcePath(value: String): String {
        val uri = URI(value)
        require(uri.host.equals(definition.baseHost, ignoreCase = true))
        return buildString {
            append(uri.rawPath.ifBlank { "/" })
            uri.rawQuery?.let { append('?').append(it) }
        }
    }

    private fun resolvePublicHost(hostname: String): List<InetAddress> {
        if (hostname.lowercase() !in allowedHosts) throw UnknownHostException("Host is not allowed by this source definition.")
        val addresses = InetAddress.getAllByName(hostname).toList()
        if (addresses.isEmpty() || addresses.any { !it.isPublicInternetAddress() }) {
            throw UnknownHostException("The source host resolves to a private or reserved network address.")
        }
        return addresses
    }

    companion object {
        const val MAX_HTML_BYTES = 5 * 1024 * 1024
        const val MAX_QUERY_LENGTH = 160
        const val MAX_TITLE_LENGTH = 500
        const val MAX_DESCRIPTION_LENGTH = 10_000
        const val MAX_LIST_ITEMS = 500
        const val MAX_CONCURRENT_REQUESTS = 2
        const val MIN_REQUEST_INTERVAL_MS = 1_000L
    }
}
