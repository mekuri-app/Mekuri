package mihon.core.migration

import android.os.Build
// KMK -->
import eu.kanade.tachiyomi.diagnostics.DiagnosticRecorder
// KMK <--
import android.os.Trace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.atomic.AtomicInteger

object Migrator {

    private val migrationTraceCookie = AtomicInteger()
    private var result: Deferred<Boolean>? = null
    val scope = CoroutineScope(Dispatchers.IO + Job())

    fun initialize(
        old: Int,
        new: Int,
        migrations: List<Migration>,
        dryrun: Boolean = false,
        onMigrationComplete: () -> Unit,
    ) {
        val migrationContext = MigrationContext(dryrun)
        val migrationJobFactory = MigrationJobFactory(migrationContext, scope) { section, migration ->
            val cookie = migrationTraceCookie.incrementAndGet()
            val canTraceAsync = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            if (canTraceAsync) Trace.beginAsyncSection(section, cookie)
            try {
                migration()
            } finally {
                if (canTraceAsync) Trace.endAsyncSection(section, cookie)
            }
        }
        val migrationStrategyFactory = MigrationStrategyFactory(migrationJobFactory, onMigrationComplete)
        val strategy = migrationStrategyFactory.create(old, new)
        result = strategy(migrations)
    }

    suspend fun await(): Boolean {
        val result = result ?: CompletableDeferred(false)
        return result.await()
    }

    fun release() {
        result = null
    }

    fun awaitAndRelease(): Boolean {
        Trace.beginSection("Mekuri.Migration.await")
        val startedAtNanos = System.nanoTime()
        return try {
            runBlocking {
                await().also { release() }
            }
        } finally {
            val durationMs = (System.nanoTime() - startedAtNanos) / 1_000_000
            logcat { "Mekuri.Migration.WaitComplete durationMs=$durationMs" }
            // KMK -->
            DiagnosticRecorder.record(
                "INFO",
                "database_migration",
                "migration_wait",
                "migration_wait_completed duration_ms=$durationMs",
            )
            // KMK <--
            Trace.endSection()
        }
    }
}
