package app.mekuri.extension.packageformat

import app.mekuri.extension.network.ExtensionNetworkPolicy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// KMK -->
/**
 * Experimental installation ownership and exact-host grants. The caller must show the user
 * the package, repository and host list and obtain explicit consent before [install]. This
 * registry is not connected to a user-facing installer. All uses of an installed extension
 * must run inside [withInstalled], including media, and must not retain the grant afterwards.
 */
internal class SandboxInstallationRegistry(
    private val directory: File,
    private val trust: RepositoryTrustStore,
    private val packages: PrivatePackageStore,
    private val repositories: TrustedSandboxRepositories,
) {
    init {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create sandbox installation directory" }
    }

    /** A pending grant cannot execute. Retrying it requires the same repository and approved hosts. */
    fun install(selection: TrustedSandboxRepositories.Selection, approvedHosts: Set<String>): SignedExtensionPackage.Manifest {
        val repositoryId = selection.repository.id
        val packageId = selection.packageEntry.id
        val enrollmentId = selection.repository.enrollmentId
        require(RepositoryTrustStore.isEnrollmentId(enrollmentId)) { "Repository requires a new explicit enrollment" }
        require(SignedExtensionPackage.isValidId(repositoryId) && SignedExtensionPackage.isValidId(packageId))
        val hosts = approvedHosts.toSet()
        ExtensionNetworkPolicy(hosts)
        return locked {
            val old = read(packageId)
            if (old == null) require(recordIds().size < MAX_INSTALLATIONS) { "Too many sandbox installations" }
            check(old == null || (!old.active && old.repositoryId == repositoryId && old.enrollmentId == enrollmentId && old.hosts.toSet() == hosts)) {
                "Package already has a different or active installation grant"
            }
            val pending = Record(2, packageId, repositoryId, hosts.sorted(), active = false, enrollmentId = enrollmentId)
            write(pending)
            val installed = repositories.installOrRecover(selection)
            write(pending.copy(active = true))
            installed
        }
    }

    /** Revoking a grant stops subsequent use but intentionally preserves the private archive and library data. */
    fun revoke(packageId: String): Boolean = locked {
        val record = file(packageId)
        if (!record.exists()) {
            false
        } else {
            check(record.delete()) { "Unable to revoke sandbox installation" }
            true
        }
    }

    /** Verifies ownership, current repository trust, and the stored package on every use. */
    fun <T> withInstalled(packageId: String, action: (RepositoryTrustStore.Repository, Set<String>) -> T): T = locked {
        val record = checkNotNull(read(packageId)) { "Sandbox package is not installed" }
        check(record.active) { "Sandbox installation is incomplete" }
        trust.withTrusted(record.repositoryId) { repository ->
            check(RepositoryTrustStore.isEnrollmentId(record.enrollmentId) && record.enrollmentId == repository.enrollmentId) {
                "Sandbox installation requires renewed consent"
            }
            checkNotNull(packages.load(packageId, repository.key)) { "Sandbox package is missing" }
            action(repository, record.hosts.toSet())
        }
    }

    /** Includes interrupted installs so a user-facing manager can retry or revoke them. */
    fun grants(): List<Grant> = locked {
        recordIds().sorted().map { id ->
            val record = checkNotNull(read(id))
            Grant(record.id, record.repositoryId, record.hosts.toSet(), record.active)
        }
    }

    data class Grant(val packageId: String, val repositoryId: String, val hosts: Set<String>, val active: Boolean)

    fun installedIds(): List<String> = locked { activeRecords().map { it.id }.sorted() }

    /** Only the owning repository may update each package, even if repositories share a key. */
    fun updateAll(): TrustedSandboxRepositories.BatchResult = locked {
        val allowed = activeRecords().filter { RepositoryTrustStore.isEnrollmentId(it.enrollmentId) }
            .groupBy { it.repositoryId }.mapValues { (_, records) ->
                records.groupBy { it.enrollmentId }.mapValues { (_, grants) -> grants.map { it.id }.toSet() }
            }
        repositories.updateAll(allowed)
    }

    private fun activeRecords(): List<Record> {
        val ids = recordIds()
        return ids.map { id -> checkNotNull(read(id)) }.filter { it.active }
    }

    private fun recordIds(): List<String> = directory.listFiles().orEmpty().asSequence()
        .filter { it.name.endsWith(".grant") }
        .map { it.name.removeSuffix(".grant") }
        .toList()
        .also { require(it.size <= MAX_INSTALLATIONS) { "Too many sandbox installations" } }

    private fun read(packageId: String): Record? {
        val file = file(packageId)
        if (!file.exists()) return null
        check(file.isFile && file.length() <= MAX_RECORD_BYTES) { "Corrupt sandbox installation" }
        val data = file.inputStream().use { input ->
            val bytes = ByteArray(MAX_RECORD_BYTES + 1)
            var count = 0
            while (count < bytes.size) {
                val amount = input.read(bytes, count, bytes.size - count)
                if (amount < 0) break
                count += amount
            }
            require(count <= MAX_RECORD_BYTES) { "Sandbox installation record too large" }
            bytes.copyOf(count)
        }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data)).toString()
        val record = json.decodeFromString<Record>(text)
        require(record.format in 1..2 && record.id == packageId && SignedExtensionPackage.isValidId(record.repositoryId)) {
            "Invalid sandbox installation record"
        }
        require(
            (record.format == 1 && record.enrollmentId.isEmpty()) ||
                (record.format == 2 && RepositoryTrustStore.isEnrollmentId(record.enrollmentId)),
        ) { "Invalid sandbox grant enrollment identity" }
        require(record.hosts.size == record.hosts.distinct().size) { "Duplicate sandbox host grants" }
        ExtensionNetworkPolicy(record.hosts.toSet())
        return record
    }

    private fun write(record: Record) {
        val bytes = json.encodeToString(record).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_RECORD_BYTES)
        val temporary = Files.createTempFile(directory.toPath(), ".grant-", ".tmp").toFile()
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(temporary.toPath(), file(record.id).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun file(id: String): File {
        require(SignedExtensionPackage.isValidId(id)) { "Invalid package ID" }
        return File(directory, "$id.grant")
    }

    private fun <T> locked(block: () -> T): T = synchronized(processLock) {
        FileOutputStream(File(directory, ".grants.lock"), true).channel.use { channel ->
            channel.lock().use { block() }
        }
    }

    @Serializable
    private data class Record(
        val format: Int,
        val id: String,
        val repositoryId: String,
        val hosts: List<String>,
        val active: Boolean,
        val enrollmentId: String = "",
    )

    private companion object {
        const val MAX_RECORD_BYTES = 16 * 1024
        const val MAX_INSTALLATIONS = 500
        val processLock = Any()
        val json = Json { ignoreUnknownKeys = false }
    }
}
// KMK <--
