package app.mekuri.extension.source

import android.content.Context
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.packageformat.RepositoryTrustStore
import app.mekuri.extension.packageformat.SandboxInstallationRegistry
import app.mekuri.extension.packageformat.TrustedSandboxRepositories
import app.mekuri.extension.updates.SandboxUpdateWorker
import app.mekuri.sandbox.ExtensionProcessSupervisor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

// KMK -->
/** Shared private storage and notifications for the experimental sandbox. Methods block on I/O. */
internal class SandboxEnvironment(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.noBackupFilesDir, "sandbox-extensions")
    private val trust = RepositoryTrustStore(File(root, "trust"))
    private val packages = PrivatePackageStore(File(root, "packages"))
    private val repositories = TrustedSandboxRepositories(trust, File(root, "repositories"), packages)
    private val installations = SandboxInstallationRegistry(File(root, "installations"), trust, packages, repositories)
    private val bindings = SandboxSourceBindings(File(root, "bindings"))
    private val runtime = SandboxRuntime(installations, ExtensionProcessSupervisor(this.context, packages), bindings)

    fun discover(liveIds: Set<Long>, historicalIds: Set<Long>) = runtime.discover(liveIds, historicalIds)

    /** The caller must display all repository metadata and independently confirm the fingerprint. */
    fun enroll(repository: RepositoryTrustStore.Repository, confirmedFingerprint: String) {
        trust.enroll(repository, confirmedFingerprint)
        changed()
    }

    /** Snapshots for a future trust manager. Operations must revalidate before acting on them. */
    fun trustedRepositories(): List<TrustedSandboxRepositories.RepositoryIdentity> = trust.ids().map { id ->
        trust.withTrusted(id) { TrustedSandboxRepositories.RepositoryIdentity.from(it) }
    }

    fun installationGrants() = installations.grants()

    /** Fetch a signed catalog after repository trust has been explicitly enrolled. */
    fun catalog(repositoryId: String) = repositories.catalog(repositoryId)

    /** The caller must show this selection and explicitly obtain consent for all exact hosts. */
    fun install(selection: TrustedSandboxRepositories.Selection, approvedHosts: Set<String>) {
        installations.install(selection, approvedHosts)
        changed()
        SandboxUpdateWorker.schedule(context)
    }

    fun revokeInstallation(packageId: String): Boolean = installations.revoke(packageId).also { if (it) changed() }

    fun revokeRepository(repositoryId: String): Boolean = trust.revoke(repositoryId).also { if (it) changed() }

    companion object {
        private val mutableChanges = MutableStateFlow(0L)
        val changes = mutableChanges.asStateFlow()

        fun changed() = mutableChanges.update { it + 1 }
    }
}
// KMK <--
