package app.mekuri.extension.packageformat

import java.io.File

// KMK -->
/**
 * Experimental coordinator: trust remains locked until the install/update completes, so
 * revocation cannot return while a previous operation still has an active grant. This class
 * is not connected to the UI or a scheduled worker. Call off the main thread.
 */
internal class TrustedSandboxRepositories(
    private val trust: RepositoryTrustStore,
    private val repositoryState: File,
    private val packages: PrivatePackageStore,
    private val fetchOverride: ((String) -> ByteArray)? = null,
) {
    /** Snapshot to display before asking the user to approve a specific package. */
    fun catalog(repositoryId: String): Catalog = trust.withTrusted(repositoryId) { repository ->
        val index = updater(repository).catalog(repository.indexUrl, repository.signatureUrl, repository.id, repository.key)
        Catalog(RepositoryIdentity.from(repository), index)
    }

    /** Rechecks the entire approved repository identity and selected signed entry at installation time. */
    fun installOrRecover(selection: Selection): SignedExtensionPackage.Manifest =
        trust.withTrusted(selection.repository.id) { repository ->
            require(RepositoryIdentity.from(repository) == selection.repository) {
                "Repository trust changed since confirmation; review it again"
            }
            updater(repository).installOrRecover(
                repository.indexUrl,
                repository.signatureUrl,
                repository.id,
                repository.key,
                selection.packageEntry,
            )
        }

    data class RepositoryIdentity(
        val id: String,
        val indexUrl: String,
        val signatureUrl: String,
        val allowedHosts: Set<String>,
        val fingerprint: String,
        val enrollmentId: String,
    ) {
        companion object {
            fun from(repository: RepositoryTrustStore.Repository) = RepositoryIdentity(
                repository.id,
                repository.indexUrl,
                repository.signatureUrl,
                repository.allowedHosts.toSet(),
                RepositoryTrustStore.fingerprint(repository.key),
                repository.enrollmentId,
            )
        }
    }

    data class Catalog(val repository: RepositoryIdentity, val index: SignedRepositoryIndex.Index) {
        fun select(packageId: String): Selection = Selection(
            repository,
            requireNotNull(index.packages.singleOrNull { it.id == packageId }) { "Package is not in the signed index" },
        )
    }

    data class Selection(val repository: RepositoryIdentity, val packageEntry: SignedRepositoryIndex.Package)

    fun update(repositoryId: String, allowedPackages: Set<String>? = null): SandboxRepositoryUpdater.Result =
        trust.withTrusted(repositoryId) { repository ->
            updater(repository).update(repository.indexUrl, repository.signatureUrl, repository.id, repository.key, allowedPackages)
        }

    /** Refresh every enrolled repository, without installing new packages. */
    fun updateAll(allowedByRepository: Map<String, Map<String, Set<String>>>? = null): BatchResult {
        val failed = mutableSetOf<String>()
        val updated = mutableMapOf<String, List<String>>()
        checkInterrupted()
        val ids = try {
            allowedByRepository?.keys?.sorted() ?: trust.ids()
        } catch (e: java.nio.channels.FileLockInterruptionException) {
            Thread.currentThread().interrupt()
            throw InterruptedException("Repository updates cancelled").apply { initCause(e) }
        }
        ids.forEach { id ->
            checkInterrupted()
            try {
                val result = if (allowedByRepository == null) {
                    update(id)
                } else {
                    trust.withTrusted(id) { repository ->
                        val allowed = allowedByRepository.getValue(id)[repository.enrollmentId].orEmpty()
                        if (allowed.isEmpty()) {
                            SandboxRepositoryUpdater.Result(emptyList(), emptyMap())
                        } else {
                            updater(repository).update(repository.indexUrl, repository.signatureUrl, repository.id, repository.key, allowed)
                        }
                    }
                }
                if (result.failed.isNotEmpty()) failed += id
                if (result.updated.isNotEmpty()) updated[id] = result.updated
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                if (e is java.nio.channels.FileLockInterruptionException) Thread.currentThread().interrupt()
                checkInterrupted()
                failed += id
            }
        }
        return BatchResult(updated, failed)
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Repository updates cancelled")
    }

    data class BatchResult(val updated: Map<String, List<String>>, val failed: Set<String>)

    private fun updater(repository: RepositoryTrustStore.Repository) = SandboxRepositoryUpdater(
        repositoryState,
        packages,
        repository.allowedHosts,
        fetchOverride,
    )
}
// KMK <--
