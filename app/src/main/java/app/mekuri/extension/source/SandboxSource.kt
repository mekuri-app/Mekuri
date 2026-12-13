package app.mekuri.extension.source

import app.mekuri.extension.packageformat.SignedExtensionPackage
import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64

// KMK -->
/**
 * Experimental data-only catalogue adapter; not registered with the app's source manager.
 * Cover and page media, filters, downloads, installation ownership, and source ID collision
 * handling remain required before it is safe to expose in the UI.
 */
internal class SandboxSource(
    packageId: String,
    private val source: SandboxResponse.Source,
    private val media: ((SandboxRequest.Media) -> File)? = null,
    private val invoke: (SandboxRequest.Request) -> SandboxResponse.Result,
) : CatalogueSource {
    override val id: Long = SandboxSourceIdentity.id(packageId, source.id)
    override val name: String = source.name
    override val lang: String = source.lang
    override val supportsLatest: Boolean = source.supportsLatest

    override suspend fun getPopularManga(page: Int): MangasPage =
        mangaPage(call(SandboxRequest.Popular(source.id, page)) as SandboxResponse.MangaPage)

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        check(supportsLatest) { "This source does not support latest updates" }
        return mangaPage(call(SandboxRequest.Latest(source.id, page)) as SandboxResponse.MangaPage)
    }

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        require(filters.isEmpty()) { "Sandbox source filters are not supported yet" }
        return mangaPage(call(SandboxRequest.Search(source.id, page, query)) as SandboxResponse.MangaPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchDetails && !fetchChapters) return SMangaUpdate(manga, chapters)
        val ref = SandboxSourceIdentity.decodeReference(id, manga.url)
        val details = if (fetchDetails) {
            val result = call(SandboxRequest.Details(source.id, ref)) as SandboxResponse.Details
            require(result.manga.ref == ref) { "Extension returned details for a different manga" }
            manga.copy().apply {
                title = result.manga.title
                result.manga.author?.let { author = it }
                result.manga.artist?.let { artist = it }
                result.manga.description?.let { description = it }
                thumbnail_url = null
                initialized = true
            }
        } else {
            manga
        }
        val chapterList = if (fetchChapters) {
            val result = call(SandboxRequest.Chapters(source.id, ref)) as SandboxResponse.Chapters
            val previous = chapters.associateBy { it.url }
            result.chapters.map { chapter ->
                val reference = SandboxSourceIdentity.encodeReference(id, chapter.ref)
                SChapter.create().apply {
                    previous[reference]?.let(::copyFrom)
                    url = reference
                    name = chapter.name
                    val number = chapter.number?.toFloat()
                    require(number == null || number.isFinite()) { "Invalid chapter number" }
                    if (number != null) chapter_number = number
                    if (chapter.scanlator != null) scanlator = chapter.scanlator
                }
            }
        } else {
            chapters
        }
        return SMangaUpdate(details, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val ref = SandboxSourceIdentity.decodeReference(id, chapter.url)
        val result = call(SandboxRequest.Pages(source.id, ref)) as SandboxResponse.Pages
        return result.pages.mapIndexed { index, page -> Page(index, SandboxSourceIdentity.encodeReference(id, page)) }
    }

    /** Consume a host-private temporary media file and always remove it, including on cancellation. */
    suspend fun <T> useMedia(reference: String, action: (File) -> T): T {
        val ref = SandboxSourceIdentity.decodeReference(id, reference)
        val fetch = checkNotNull(media) { "Sandbox media is not available" }
        return runInterruptible(Dispatchers.IO) {
            val file = fetch(SandboxRequest.Media(source.id, ref))
            try {
                action(file)
            } finally {
                file.delete()
            }
        }
    }

    private suspend fun call(request: SandboxRequest.Request): SandboxResponse.Result =
        runInterruptible(Dispatchers.IO) { invoke(request) }

    private fun mangaPage(result: SandboxResponse.MangaPage): MangasPage =
        MangasPage(result.manga.map { manga(it, initialized = false) }, result.hasNextPage)

    private fun manga(result: SandboxResponse.Manga, initialized: Boolean): SManga = SManga.create().apply {
        url = SandboxSourceIdentity.encodeReference(id, result.ref)
        title = result.title
        author = result.author
        artist = result.artist
        description = result.description
        this.initialized = initialized
        // A cover reference is not an HTTP URL; never let the host fetch it directly.
        thumbnail_url = null
    }

    override fun toString(): String = name
}

/** Stable IDs namespace extension-local source IDs; the registrar MUST still reject collisions. */
internal object SandboxSourceIdentity {
    private const val PREFIX = "mekuri-sandbox-ref:"
    private const val MAX_REF_CHARS = 2048
    private const val MAX_TOKEN_CHARS = 12 * 1024

    fun id(packageId: String, localId: Long): Long {
        require(SignedExtensionPackage.isValidId(packageId) && localId != 0L) { "Invalid sandbox source identity" }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("mekuri-sandbox-source-v1\u0000".toByteArray(Charsets.UTF_8))
        digest.update(packageId.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
        digest.update(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(localId).array())
        return ByteBuffer.wrap(digest.digest()).long or Long.MIN_VALUE
    }

    fun encodeReference(sourceId: Long, reference: String): String {
        validateReference(reference)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(reference.toByteArray(Charsets.UTF_8))
        return "$PREFIX$sourceId/$encoded".also { require(it.length <= MAX_TOKEN_CHARS) }
    }

    fun decodeReference(sourceId: Long, value: String): String {
        require(value.length <= MAX_TOKEN_CHARS && value.startsWith("$PREFIX$sourceId/")) { "Invalid sandbox reference" }
        val encoded = value.substringAfter('/')
        val bytes = Base64.getUrlDecoder().decode(encoded)
        val decoded = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
        validateReference(decoded)
        require(encodeReference(sourceId, decoded) == value) { "Noncanonical sandbox reference" }
        return decoded
    }

    private fun validateReference(reference: String) {
        require(reference.isNotBlank() && reference.length <= MAX_REF_CHARS && reference.none(Char::isISOControl)) {
            "Invalid sandbox reference"
        }
    }
}
// KMK <--
