package eu.kanade.tachiyomi.ui.reader.loader

import app.mekuri.extension.source.SandboxSource
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// KMK -->
/** Reader integration for sandbox sources. It remains unreachable until sources are registered. */
internal class SandboxPageLoader(
    private val chapter: ReaderChapter,
    private val source: SandboxSource,
    private val cache: SandboxPageCache = ChapterSandboxPageCache(Injekt.get()),
) : PageLoader() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pageLocks = ConcurrentHashMap<Int, Mutex>()
    override var isLocal: Boolean = false

    override suspend fun getPages(): List<ReaderPage> = source.getPageList(chapter.chapter)
        .mapIndexed { index, page -> ReaderPage(index, page.url) }

    override suspend fun loadPage(page: ReaderPage) {
        val job = scope.async { load(page, force = false) }
        try {
            job.await()
        } catch (e: CancellationException) {
            job.cancel()
            throw e
        }
    }

    override fun retryPage(page: ReaderPage) {
        if (isRecycled) return
        page.status = Page.State.LoadPage
        scope.launch { load(page, force = true) }
    }

    private suspend fun load(page: ReaderPage, force: Boolean) {
        pageLocks.computeIfAbsent(page.index) { Mutex() }.withLock {
            if (isRecycled) return
            try {
                if (force || !cache.contains(page.url)) {
                    page.status = Page.State.DownloadImage
                    source.useMedia(page.url) { file -> cache.put(page.url, file) }
                }
                if (!cache.contains(page.url)) throw IOException("Sandbox image was not cached")
                if (isRecycled) return
                page.stream = { cache.file(page.url).inputStream() }
                page.status = Page.State.Ready
            } catch (e: CancellationException) {
                if (!isRecycled) page.status = Page.State.Queue
                throw e
            } catch (e: Exception) {
                if (!isRecycled) page.status = Page.State.Error(e)
            }
        }
    }

    override fun recycle() {
        super.recycle()
        scope.cancel()
    }
}

internal interface SandboxPageCache {
    fun contains(key: String): Boolean
    fun put(key: String, file: File)
    fun file(key: String): File
}

private class ChapterSandboxPageCache(private val cache: ChapterCache) : SandboxPageCache {
    override fun contains(key: String) = cache.isImageInCache(key)
    override fun put(key: String, file: File) = file.inputStream().use { cache.putSandboxImageToCache(key, it) }
    override fun file(key: String) = cache.getImageFile(key)
}
// KMK <--
