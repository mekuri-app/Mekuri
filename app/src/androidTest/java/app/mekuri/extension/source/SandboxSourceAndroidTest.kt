package app.mekuri.extension.source

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.packageformat.RepositoryTrustStore
import app.mekuri.extension.packageformat.SandboxInstallationRegistry
import app.mekuri.extension.packageformat.TestPackageFactory
import app.mekuri.extension.packageformat.TrustedSandboxRepositories
import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import app.mekuri.sandbox.ExtensionProcessSupervisor
import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.SandboxPageCache
import eu.kanade.tachiyomi.ui.reader.loader.SandboxPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.source.repository.SourceRepository
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class SandboxSourceAndroidTest {
    @Test
    fun installedSandboxSourcesBecomeDiscoverableAndDisappearAfterRevocation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = Injekt.get<SourceManager>()
        withTimeout(30_000) { manager.isInitialized.first { it } }
        val directory = context.cacheDir.resolve("sandbox-registration-${System.nanoTime()}")
        check(directory.mkdirs())
        val root = context.noBackupFilesDir.resolve("sandbox-extensions")
        val suffix = "p${System.nanoTime()}"
        val packageId = "test.registration.$suffix"
        val repositoryId = "test.repository.$suffix"
        val sourceId = SandboxSourceIdentity.id(packageId, 1)
        val trust = RepositoryTrustStore(root.resolve("trust"))
        val packages = PrivatePackageStore(root.resolve("packages"))
        var installations: SandboxInstallationRegistry? = null
        try {
            val apk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
            val dex = ZipFile(apk).use { zip ->
                val marker = "Lapp/mekuri/extension/EntryPoint;"
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                    .first { it.toString(Charsets.ISO_8859_1).contains(marker) }
            }
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val archive = TestPackageFactory.create(directory, packageId, 1, dex, keys).readBytes()
            val hash = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
            val index = """{"format":1,"id":"$repositoryId","sequence":1,"packages":[{"id":"$packageId","version":1,"sha256":"$hash","url":"https://example.com/package"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(keys.private)
                update(index)
                sign()
            }
            val repository = RepositoryTrustStore.Repository(
                repositoryId,
                "https://example.com/index",
                "https://example.com/signature",
                setOf("example.com"),
                keys.public,
            )
            trust.enroll(repository, RepositoryTrustStore.fingerprint(keys.public))
            val repositories = TrustedSandboxRepositories(trust, root.resolve("repositories"), packages) { url ->
                when (url) {
                    repository.indexUrl -> index
                    repository.signatureUrl -> signature
                    else -> archive
                }
            }
            val registry = SandboxInstallationRegistry(root.resolve("installations"), trust, packages, repositories)
            installations = registry
            registry.install(repositories.catalog(repositoryId).select(packageId), setOf("example.com"))
            SandboxEnvironment.changed()
            val source = withTimeout(45_000) {
                manager.sources.first { list -> list.any { it.id == sourceId } }.single { it.id == sourceId }
            }
            assertEquals("Fixture", source.name)
            val browse = Injekt.get<SourceRepository>()
            withTimeout(15_000) { browse.getOnlineSources().first { list -> list.any { it.id == sourceId } } }
            assertEquals("Fixture", source.getSearchManga(1, "fixture", FilterList()).mangas.single().title)
            assertTrue(registry.revoke(packageId))
            SandboxEnvironment.changed()
            withTimeout(45_000) { manager.sources.first { list -> list.none { it.id == sourceId } } }
        } finally {
            installations?.revoke(packageId)
            trust.revoke(repositoryId)
            SandboxEnvironment.changed()
            root.resolve("packages/$packageId.mext").delete()
            root.resolve("packages/.$packageId.lock").delete()
            root.resolve("repositories/$repositoryId.index-state").delete()
            root.resolve("repositories/.$repositoryId.lock").delete()
            root.resolve("bindings/$sourceId.binding").delete()
            directory.deleteRecursively()
        }
        Unit
    }

    @Test
    fun signedPrivateFixtureCanSearchAndDescribeChaptersThroughTheIsolatedAdapter() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("sandbox-adapter-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val testApk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
            val dex = ZipFile(testApk).use { zip ->
                val marker = "Lapp/mekuri/extension/EntryPoint;"
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                    .first { it.toString(Charsets.ISO_8859_1).contains(marker) }
            }
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val packageId = "test.example.source"
            val repositoryId = "test.example.repository"
            val archive = TestPackageFactory.create(directory, packageId, 1, dex, keys).readBytes()
            val hash = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
            val index = """{"format":1,"id":"$repositoryId","sequence":1,"packages":[{"id":"$packageId","version":1,"sha256":"$hash","url":"https://example.com/package"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(keys.private)
                update(index)
                sign()
            }
            val trust = RepositoryTrustStore(directory.resolve("trust"))
            val repository = RepositoryTrustStore.Repository(
                repositoryId,
                "https://example.com/index",
                "https://example.com/signature",
                setOf("example.com"),
                keys.public,
            )
            trust.enroll(repository, RepositoryTrustStore.fingerprint(keys.public))
            val packages = PrivatePackageStore(directory.resolve("packages"))
            val manager = TrustedSandboxRepositories(trust, directory.resolve("state"), packages) { url ->
                when (url) {
                    repository.indexUrl -> index
                    repository.signatureUrl -> signature
                    else -> archive
                }
            }
            val installations = SandboxInstallationRegistry(directory.resolve("installations"), trust, packages, manager)
            installations.install(manager.catalog(repositoryId).select(packageId), setOf("example.com"))
            val supervisor = ExtensionProcessSupervisor(context, packages)
            val runtime = SandboxRuntime(installations, supervisor, SandboxSourceBindings(directory.resolve("bindings")))
            val sourceId = SandboxSourceIdentity.id(packageId, 1)
            val collided = runtime.discover(setOf(sourceId))
            assertTrue(collided.sources.isEmpty())
            assertEquals(setOf(packageId), collided.failures.keys)
            val snapshot = runtime.discover(setOf(0L))
            assertTrue(snapshot.failures.isEmpty())
            val source = snapshot.sources.single()
            assertEquals(source.id, runtime.discover(setOf(0L), setOf(source.id)).sources.single().id)
            assertTrue(runtime.discover(setOf(source.id)).sources.isEmpty())
            val manga = source.getSearchManga(1, "fixture", FilterList()).mangas.single()
            assertEquals("Fixture", manga.title)
            assertNull(manga.thumbnail_url)
            val result = source.getMangaUpdate(manga, emptyList(), true, true)
            assertEquals("Fixture Details", result.manga.title)
            assertEquals("Chapter 1", result.chapters.single().name)
            val pages = source.getPageList(result.chapters.single())
            assertTrue(pages.single().url.startsWith("mekuri-sandbox-ref:"))
            assertNull(pages.single().imageUrl)
            val chapter = ReaderChapter(
                ChapterImpl().apply {
                    url = result.chapters.single().url
                    name = result.chapters.single().name
                },
            )
            val cached = directory.resolve("image.cache")
            val cache = object : SandboxPageCache {
                override fun contains(key: String) = cached.exists()
                override fun put(key: String, file: File) {
                    file.copyTo(cached, overwrite = true)
                }
                override fun file(key: String) = cached
            }
            val loader = SandboxPageLoader(chapter, source, cache)
            try {
                val page = loader.getPages().single()
                loader.loadPage(page)
                assertEquals(Page.State.Ready, page.status)
                assertEquals(600L * 1024, page.stream!!.invoke().use { it.readBytes().size.toLong() })
            } finally {
                loader.recycle()
            }
            assertTrue(trust.revoke(repositoryId))
            assertThrows(IllegalStateException::class.java) {
                installations.withInstalled(packageId) { trusted, hosts ->
                    supervisor.invoke(packageId, trusted.key, SandboxRequest.Search(1, 1, "fixture"), hosts)
                }
            }
            Unit
        } finally {
            directory.deleteRecursively()
        }
    }
}
