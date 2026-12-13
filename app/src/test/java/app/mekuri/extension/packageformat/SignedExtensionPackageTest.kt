package app.mekuri.extension.packageformat

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SignedExtensionPackageTest {
    @TempDir
    lateinit var temporary: Path
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val id = "example.test.source"
    private val payload = "test extension data".toByteArray()

    private fun manifest(version: Long = 2, contents: ByteArray = payload, id: String = this.id): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(contents).joinToString("") { "%02x".format(it) }
        return """{"format":1,"id":"$id","version":$version,"payloadSha256":"$digest"}"""
    }

    private fun archive(
        manifest: String = manifest(),
        contents: ByteArray = payload,
        signer: KeyPair = key,
        extraName: String? = null,
    ): File {
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(signer.private)
            update(manifest.toByteArray())
            sign()
        }
        val file = temporary.resolve("extension.zip").toFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            fun write(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            write("manifest.json", manifest.toByteArray())
            write("payload.bin", contents)
            write("manifest.sig", signature)
            if (extraName != null) write(extraName, byteArrayOf(1))
        }
        return file
    }

    @Test
    fun `accepts a trusted matching package and strictly newer update`() {
        val result = SignedExtensionPackage.verify(archive(), id, key.public, currentVersion = 1)
        result.manifest.version shouldBe 2
        result.payload.toList() shouldBe payload.toList()
    }

    @Test
    fun `rejects another signing key and a tampered payload`() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(signer = other), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) {
            SignedExtensionPackage.verify(archive(contents = "modified".toByteArray()), id, key.public)
        }
    }

    @Test
    fun `rejects identity mismatch rollback and extra paths`() {
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(), "other.source", key.public) }
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(), id, key.public, currentVersion = 2) }
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(archive(extraName = "../escape"), id, key.public) }
    }

    @Test
    fun `rejects oversized decompressed payloads`() {
        val tooLarge = ByteArray(8 * 1024 * 1024 + 1)
        val file = archive(manifest(contents = tooLarge), tooLarge)
        assertThrows(IllegalArgumentException::class.java) { SignedExtensionPackage.verify(file, id, key.public) }
    }

    @Test
    fun `private store preserves verified package across updates and rejects invalid replacements`() {
        val directory = temporary.resolve("packages").toFile()
        val store = PrivatePackageStore(directory)
        store.load(id, key.public) shouldBe null
        store.install(archive(manifest(version = 2)), id, key.public).version shouldBe 2
        PrivatePackageStore(directory).load(id, key.public)!!.payload.toList() shouldBe payload.toList()
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 2)), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 1)), id, key.public) }
        assertThrows(IllegalArgumentException::class.java) {
            store.install(archive(manifest(version = 3), contents = "tampered".toByteArray()), id, key.public)
        }
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) {
            store.install(archive(manifest(version = 3), signer = other), id, other.public)
        }
        store.load(id, key.public)!!.manifest.version shouldBe 2
        store.install(archive(manifest(version = 3)), id, key.public).version shouldBe 3
        store.load(id, key.public)!!.manifest.version shouldBe 3
        directory.listFiles()!!.any { it.name.endsWith(".tmp") } shouldBe false
    }

    @Test
    fun `private store rejects invalid identities and corrupted existing state`() {
        val directory = temporary.resolve("packages").toFile()
        val store = PrivatePackageStore(directory)
        assertThrows(IllegalArgumentException::class.java) { store.load("../escape", key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(), "../escape", key.public) }
        store.install(archive(), id, key.public)
        directory.resolve("$id.mext").writeText("corrupted")
        assertThrows(IllegalArgumentException::class.java) { store.load(id, key.public) }
        assertThrows(IllegalArgumentException::class.java) { store.install(archive(manifest(version = 3)), id, key.public) }
        directory.resolve("$id.mext").readText() shouldBe "corrupted"
    }

    @Test
    fun `signed repository updates installed packages without installing new ones or accepting replay`() {
        val store = PrivatePackageStore(temporary.resolve("private").toFile())
        store.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).readBytes()
        val otherId = "example.other.source"
        val content = mutableMapOf<String, ByteArray>()
        val downloads = mutableListOf<String>()
        val updater = SandboxRepositoryUpdater(
            temporary.resolve("repositories").toFile(),
            store,
            setOf("example.com"),
        ) { url ->
            downloads += url
            content.getValue(url)
        }
        fun index(sequence: Long, packageUrl: String = "https://example.com/package", signer: KeyPair = key): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256").digest(version2).joinToString("") { "%02x".format(it) }
            val bytes = """{"format":1,"id":"example.repository","sequence":$sequence,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"$packageUrl"},{"id":"$otherId","version":1,"sha256":"$digest","url":"https://example.com/other"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(signer.private)
                update(bytes)
                sign()
            }
            content["https://example.com/index"] = bytes
            content["https://example.com/signature"] = signature
            content["https://example.com/package"] = version2
            return bytes
        }
        fun update(trusted: KeyPair = key) = updater.update(
            "https://example.com/index",
            "https://example.com/signature",
            "example.repository",
            trusted.public,
        )
        index(10)
        update().updated shouldBe listOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 2
        store.load(otherId, key.public) shouldBe null
        ("https://example.com/other" in downloads) shouldBe false
        update().updated shouldBe emptyList()
        index(9)
        assertThrows(IllegalArgumentException::class.java) { update() }
        index(10, packageUrl = "https://example.com/different")
        assertThrows(IllegalArgumentException::class.java) { update() }
        index(11, packageUrl = "https://evil.example/package")
        assertThrows(IllegalArgumentException::class.java) { update() }
        val signed = index(11)
        content["https://example.com/index"] = signed + byteArrayOf(32)
        assertThrows(IllegalArgumentException::class.java) { update() }
        val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        index(11, signer = otherKey)
        assertThrows(IllegalArgumentException::class.java) { update(otherKey) }
        store.load(id, key.public)!!.manifest.version shouldBe 2
    }

    @Test
    fun `repository download failure preserves installed package and permits retry of same index`() {
        val store = PrivatePackageStore(temporary.resolve("private").toFile())
        store.install(archive(manifest(version = 1)), id, key.public)
        val goodArchive = archive(manifest(version = 2)).readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(goodArchive).joinToString("") { "%02x".format(it) }
        val index = """{"format":1,"id":"example.repository","sequence":1,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(index)
            sign()
        }
        var download = "tampered".toByteArray()
        val updater = SandboxRepositoryUpdater(
            temporary.resolve("repositories").toFile(),
            store,
            setOf("example.com"),
        ) { url ->
            when (url) {
                "https://example.com/index" -> index
                "https://example.com/signature" -> signature
                else -> download
            }
        }
        fun update() = updater.update("https://example.com/index", "https://example.com/signature", "example.repository", key.public)
        update().failed.keys shouldBe setOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 1
        download = goodArchive
        update().updated shouldBe listOf(id)
        store.load(id, key.public)!!.manifest.version shouldBe 2
    }

    @Test
    fun `trusted update batch retries failures and never installs new packages`() {
        val packages = PrivatePackageStore(temporary.resolve("private").toFile())
        packages.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(version2).joinToString("") { "%02x".format(it) }
        val index = """{"format":1,"id":"example.repository","sequence":1,"packages":[{"id":"$id","version":2,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key.private)
            update(index)
            sign()
        }
        val trust = RepositoryTrustStore(temporary.resolve("trust").toFile())
        val repository = RepositoryTrustStore.Repository(
            "example.repository",
            "https://example.com/index",
            "https://example.com/signature",
            setOf("example.com"),
            key.public,
        )
        val badRepository = repository.copy(id = "bad.repository", indexUrl = "https://example.com/missing")
        val fingerprint = RepositoryTrustStore.fingerprint(key.public)
        trust.enroll(repository, fingerprint)
        trust.enroll(badRepository, fingerprint)
        var download = "bad".toByteArray()
        val manager = TrustedSandboxRepositories(trust, temporary.resolve("repositories").toFile(), packages) { url ->
            when (url) {
                repository.indexUrl -> index
                repository.signatureUrl -> signature
                "https://example.com/package" -> download
                else -> throw java.io.IOException("offline")
            }
        }
        manager.updateAll().failed shouldBe setOf(repository.id, badRepository.id)
        packages.load(id, key.public)!!.manifest.version shouldBe 1
        download = version2
        val result = manager.updateAll()
        result.updated shouldBe mapOf(repository.id to listOf(id))
        result.failed shouldBe setOf(badRepository.id)
        packages.load(id, key.public)!!.manifest.version shouldBe 2
        trust.revoke(badRepository.id)
        manager.updateAll().failed shouldBe emptySet()
        try {
            Thread.currentThread().interrupt()
            assertThrows(InterruptedException::class.java) { manager.updateAll() }
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `installation grants bind hosts and restrict updates to the owning repository`() {
        val packages = PrivatePackageStore(temporary.resolve("private").toFile())
        val trust = RepositoryTrustStore(temporary.resolve("trust").toFile())
        val first = RepositoryTrustStore.Repository(
            "example.repository",
            "https://example.com/index-a",
            "https://example.com/signature-a",
            setOf("example.com"),
            key.public,
        )
        val second = first.copy(
            id = "other.repository",
            indexUrl = "https://example.com/index-b",
            signatureUrl = "https://example.com/signature-b",
        )
        val fingerprint = RepositoryTrustStore.fingerprint(key.public)
        trust.enroll(first, fingerprint)
        trust.enroll(second, fingerprint)
        val version1 = archive(manifest(version = 1)).readBytes()
        val version2 = archive(manifest(version = 2)).readBytes()
        val content = mutableMapOf<String, ByteArray>()
        fun index(repository: RepositoryTrustStore.Repository, sequence: Long, version: Long, bytes: ByteArray) {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val data = """{"format":1,"id":"${repository.id}","sequence":$sequence,"packages":[{"id":"$id","version":$version,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
            val signature = Signature.getInstance("SHA256withRSA").run {
                initSign(key.private)
                update(data)
                sign()
            }
            content[repository.indexUrl] = data
            content[repository.signatureUrl] = signature
        }
        index(first, 1, 1, version1)
        index(second, 1, 2, version2)
        content["https://example.com/package"] = "corrupt".toByteArray()
        val fetched = mutableListOf<String>()
        val repositories = TrustedSandboxRepositories(trust, temporary.resolve("states").toFile(), packages) { url ->
            fetched += url
            content.getValue(url)
        }
        val registry = SandboxInstallationRegistry(temporary.resolve("grants").toFile(), trust, packages, repositories)
        val selectedV1 = repositories.catalog(first.id).select(id)
        assertThrows(IllegalArgumentException::class.java) { registry.install(selectedV1, setOf("reader.example")) }
        registry.installedIds() shouldBe emptyList()
        registry.grants() shouldBe listOf(SandboxInstallationRegistry.Grant(id, first.id, setOf("reader.example"), active = false))
        assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        assertThrows(IllegalStateException::class.java) { registry.install(selectedV1, setOf("other.example")) }
        content["https://example.com/package"] = version1
        registry.install(selectedV1, setOf("reader.example")).version shouldBe 1
        registry.installedIds() shouldBe listOf(id)
        registry.grants() shouldBe listOf(SandboxInstallationRegistry.Grant(id, first.id, setOf("reader.example"), active = true))
        registry.withInstalled(id) { repo, hosts ->
            repo.id shouldBe first.id
            hosts shouldBe setOf("reader.example")
        }
        fetched.clear()
        registry.updateAll().failed shouldBe emptySet()
        (second.indexUrl in fetched) shouldBe false
        packages.load(id, key.public)!!.manifest.version shouldBe 1
        index(first, 2, 2, version2)
        content["https://example.com/package"] = version2
        registry.updateAll().updated shouldBe mapOf(first.id to listOf(id))
        packages.load(id, key.public)!!.manifest.version shouldBe 2
        registry.revoke(id) shouldBe true
        registry.grants() shouldBe emptyList()
        assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        fetched.clear()
        val selectedV2 = repositories.catalog(first.id).select(id)
        registry.install(selectedV2, setOf("reader.example")).version shouldBe 2
        ("https://example.com/package" in fetched) shouldBe false
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val operation = executor.submit {
                registry.withInstalled(id) { _, _ ->
                    started.countDown()
                    check(finish.await(10, TimeUnit.SECONDS))
                }
            }
            check(started.await(10, TimeUnit.SECONDS))
            val revoke = executor.submit<Boolean> { registry.revoke(id) }
            assertThrows(java.util.concurrent.TimeoutException::class.java) { revoke.get(200, TimeUnit.MILLISECONDS) }
            finish.countDown()
            operation.get(10, TimeUnit.SECONDS)
            revoke.get(10, TimeUnit.SECONDS) shouldBe true
            assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        } finally {
            finish.countDown()
            executor.shutdownNow()
        }
        registry.install(selectedV2, setOf("reader.example")).version shouldBe 2
        trust.revoke(first.id)
        assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        trust.enroll(first, fingerprint)
        assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        fetched.clear()
        registry.updateAll().updated shouldBe emptyMap()
        fetched shouldBe emptyList()
        val reapproved = repositories.catalog(first.id).select(id)
        assertThrows(IllegalStateException::class.java) { registry.install(reapproved, setOf("reader.example")) }
        registry.revoke(id) shouldBe true
        registry.install(reapproved, setOf("reader.example")).version shouldBe 2
        registry.withInstalled(id) { _, hosts -> hosts shouldBe setOf("reader.example") }
    }

    @Test
    fun `older grants without enrollment identity remain visible but cannot execute or update`() {
        val packages = PrivatePackageStore(temporary.resolve("private").toFile())
        packages.install(archive(manifest(version = 1)), id, key.public)
        val trustDirectory = temporary.resolve("trust").toFile().apply { mkdirs() }
        val grantsDirectory = temporary.resolve("grants").toFile().apply { mkdirs() }
        val repositoryId = "example.repository"
        val encodedKey = Base64.getEncoder().encodeToString(key.public.encoded)
        trustDirectory.resolve("$repositoryId.repo").writeText(
            """{"format":1,"id":"$repositoryId","indexUrl":"https://example.com/index","signatureUrl":"https://example.com/signature","allowedHosts":["example.com"],"key":"$encodedKey"}""",
        )
        grantsDirectory.resolve("$id.grant").writeText(
            """{"format":1,"id":"$id","repositoryId":"$repositoryId","hosts":["reader.example"],"active":true}""",
        )
        val trust = RepositoryTrustStore(trustDirectory)
        var networkCalls = 0
        val repositories = TrustedSandboxRepositories(trust, temporary.resolve("states").toFile(), packages) {
            networkCalls++
            throw IllegalStateException("Unexpected network call")
        }
        val registry = SandboxInstallationRegistry(grantsDirectory, trust, packages, repositories)
        trust.withTrusted(repositoryId) { it.enrollmentId shouldBe "" }
        registry.grants() shouldBe listOf(SandboxInstallationRegistry.Grant(id, repositoryId, setOf("reader.example"), active = true))
        assertThrows(IllegalStateException::class.java) { registry.withInstalled(id) { _, _ -> } }
        registry.updateAll().updated shouldBe emptyMap()
        networkCalls shouldBe 0
        registry.revoke(id) shouldBe true
        trust.revoke(repositoryId) shouldBe true
    }

    @Test
    fun `catalog consent rejects changed package and changed repository trust`() {
        val packages = PrivatePackageStore(temporary.resolve("private").toFile())
        val trust = RepositoryTrustStore(temporary.resolve("trust").toFile())
        val repo = RepositoryTrustStore.Repository(
            "example.repository",
            "https://example.com/index",
            "https://example.com/signature",
            setOf("example.com"),
            key.public,
        )
        val fingerprint = RepositoryTrustStore.fingerprint(key.public)
        trust.enroll(repo, fingerprint)
        val version1 = archive(manifest(version = 1)).readBytes()
        val version2 = archive(manifest(version = 2)).readBytes()
        val content = mutableMapOf<String, ByteArray>()
        var downloads = 0
        fun publish(sequence: Long, version: Long, bytes: ByteArray) {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val index = """{"format":1,"id":"${repo.id}","sequence":$sequence,"packages":[{"id":"$id","version":$version,"sha256":"$digest","url":"https://example.com/package"}]}""".toByteArray()
            content[repo.indexUrl] = index
            content[repo.signatureUrl] = Signature.getInstance("SHA256withRSA").run {
                initSign(key.private)
                update(index)
                sign()
            }
            content["https://example.com/package"] = bytes
        }
        val repositories = TrustedSandboxRepositories(trust, temporary.resolve("states").toFile(), packages) { url ->
            if (url == "https://example.com/package") downloads++
            content.getValue(url)
        }
        val registry = SandboxInstallationRegistry(temporary.resolve("grants").toFile(), trust, packages, repositories)
        publish(1, 1, version1)
        val catalog = repositories.catalog(repo.id)
        catalog.repository.fingerprint shouldBe fingerprint
        catalog.index.sequence shouldBe 1
        val selectedV1 = catalog.select(id)
        assertThrows(IllegalArgumentException::class.java) { catalog.select("example.missing") }
        downloads shouldBe 0
        publish(2, 2, version2)
        assertThrows(IllegalArgumentException::class.java) { registry.install(selectedV1, setOf("reader.example")) }
        downloads shouldBe 0
        registry.installedIds() shouldBe emptyList()
        packages.load(id, key.public) shouldBe null
        val selectedV2 = repositories.catalog(repo.id).select(id)
        trust.revoke(repo.id) shouldBe true
        trust.enroll(repo.copy(allowedHosts = setOf("example.com", "extra.example")), fingerprint)
        assertThrows(IllegalArgumentException::class.java) { registry.install(selectedV2, setOf("reader.example")) }
        downloads shouldBe 0
        val reviewed = repositories.catalog(repo.id).select(id)
        assertThrows(IllegalStateException::class.java) { registry.install(reviewed, setOf("reader.example")) }
        registry.revoke(id) shouldBe true
        registry.install(reviewed, setOf("reader.example")).version shouldBe 2
        downloads shouldBe 1
        registry.withInstalled(id) { _, hosts -> hosts shouldBe setOf("reader.example") }
    }

    @Test
    fun `concurrent stores cannot replace a newer version with an older version`() {
        val directory = temporary.resolve("packages").toFile()
        val first = PrivatePackageStore(directory)
        val second = PrivatePackageStore(directory)
        first.install(archive(manifest(version = 1)), id, key.public)
        val version2 = archive(manifest(version = 2)).copyTo(temporary.resolve("v2.zip").toFile())
        val version3 = archive(manifest(version = 3)).copyTo(temporary.resolve("v3.zip").toFile())
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val a = executor.submit {
                start.await()
                try {
                    first.install(version2, id, key.public)
                } catch (_: IllegalArgumentException) {
                    // Version 3 may already have committed.
                }
            }
            val b = executor.submit {
                start.await()
                second.install(version3, id, key.public)
            }
            start.countDown()
            a.get(10, TimeUnit.SECONDS)
            b.get(10, TimeUnit.SECONDS)
            first.load(id, key.public)!!.manifest.version shouldBe 3
        } finally {
            executor.shutdownNow()
        }
    }
}
