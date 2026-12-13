package app.mekuri.extension.source

import app.mekuri.extension.packageformat.SandboxInstallationRegistry
import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import app.mekuri.sandbox.ExtensionProcessSupervisor

// KMK -->
/**
 * Experimental source discovery, not connected to AndroidSourceManager or the installer UI.
 * The eventual registrar must include existing persisted source IDs in [reservedSourceIds],
 * retain stable ownership mappings, and refresh when grants or packages change.
 */
internal class SandboxRuntime(
    private val installations: SandboxInstallationRegistry,
    private val supervisor: ExtensionProcessSupervisor,
) {
    /** Call off the main thread; a broken package is reported and does not hide other packages. */
    fun discover(reservedSourceIds: Set<Long>): Snapshot {
        val failures = mutableMapOf<String, String>()
        val candidates = mutableListOf<Candidate>()
        installations.installedIds().forEach { packageId ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException("Sandbox discovery cancelled")
            try {
                val sources = installations.withInstalled(packageId) { repository, hosts ->
                    supervisor.invoke(packageId, repository.key, SandboxRequest.Sources(), hosts) as SandboxResponse.Sources
                }
                sources.sources.forEach { info ->
                    val source = SandboxSource(
                        packageId,
                        info,
                        media = { request ->
                            installations.withInstalled(packageId) { repository, hosts ->
                                supervisor.fetchMedia(packageId, repository.key, request, hosts)
                            }
                        },
                    ) { request ->
                        installations.withInstalled(packageId) { repository, hosts ->
                            supervisor.invoke(packageId, repository.key, request, hosts)
                        }
                    }
                    candidates += Candidate(packageId, source)
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (_: Exception) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("Sandbox discovery cancelled")
                failures[packageId] = "Sandbox source discovery failed"
            }
        }
        val collisions = candidates.groupBy { it.source.id }
            .filter { (id, entries) -> id in reservedSourceIds || entries.size > 1 }
            .values.flatten().map { it.packageId }.toSet()
        collisions.forEach { failures[it] = "Sandbox source ID collision" }
        return Snapshot(
            candidates.filterNot { it.packageId in failures }.map { it.source },
            failures,
        )
    }

    data class Snapshot(val sources: List<SandboxSource>, val failures: Map<String, String>)
    private data class Candidate(val packageId: String, val source: SandboxSource)
}
// KMK <--
