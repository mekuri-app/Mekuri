package mihon.core.migration

// KMK -->
import eu.kanade.tachiyomi.diagnostics.DiagnosticRecorder
// KMK <--
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import tachiyomi.core.common.util.system.logcat

class MigrationJobFactory(
    private val migrationContext: MigrationContext,
    private val scope: CoroutineScope,
    private val traceMigration: suspend (String, suspend () -> Boolean) -> Boolean = { _, migration -> migration() },
) {

    fun create(migrations: List<Migration>): Deferred<Boolean> = with(scope) {
        return migrations.sortedBy { it.version }
            .fold(CompletableDeferred(true)) { acc: Deferred<Boolean>, migration: Migration ->
                if (!migrationContext.dryrun) {
                    logcat {
                        "Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
                    }
                    async(start = CoroutineStart.UNDISPATCHED) {
                        val prev = acc.await()
                        val startedAtNanos = System.nanoTime()
                        try {
                            traceMigration("Mekuri.Migration.Step.${migration.version}") {
                                migration(migrationContext) || prev
                            }
                        } finally {
                            val durationMs = (System.nanoTime() - startedAtNanos) / 1_000_000
                            logcat {
                                "Mekuri.Migration.StepComplete version=${migration.version} durationMs=$durationMs"
                            }
                            // KMK -->
                            DiagnosticRecorder.record(
                                "INFO",
                                "database_migration",
                                "migration_step",
                                "migration_step_completed version=${migration.version} duration_ms=$durationMs",
                            )
                            // KMK <--
                        }
                    }
                } else {
                    logcat {
                        "(Dry-run) Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
                    }
                    CompletableDeferred(true)
                }
            }
    }
}
