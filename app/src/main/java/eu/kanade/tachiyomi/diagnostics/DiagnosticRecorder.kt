package eu.kanade.tachiyomi.diagnostics

import android.content.Context
// KMK -->
import eu.kanade.tachiyomi.network.DiagnosticNetworkReporter
// KMK <--
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

// KMK -->
/** Consent-gated, app-owned diagnostic history. It never reads Android's global Logcat. */
object DiagnosticRecorder : DiagnosticNetworkReporter {
    private const val MAX_MEMORY_EVENTS = 250
    private const val MAX_FILE_BYTES = 256 * 1024L
    private const val MAX_EVENT_BYTES = 8 * 1024

    private val processStartedNanos = System.nanoTime()
    private val consentGeneration = AtomicLong(0)
    private val lock = Any()
    private val writeLock = Any()
    private val events = ArrayDeque<DiagnosticEvent>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mekuri-diagnostics").apply { isDaemon = true }
    }
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile private var applicationContext: Context? = null
    @Volatile private var enabled = false
    @Volatile private var crashReportsEnabled = true
    @Volatile private var errorReportsEnabled = true
    @Volatile private var performanceReportsEnabled = true

    val isEnabled: Boolean get() = enabled

    fun initialize(context: Context, isEnabled: Boolean) {
        applicationContext = context.applicationContext
        setEnabled(isEnabled)
    }

    fun setCategories(crashes: Boolean, errors: Boolean, performance: Boolean) {
        crashReportsEnabled = crashes
        errorReportsEnabled = errors
        performanceReportsEnabled = performance
    }

    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        val generation = consentGeneration.incrementAndGet()
        val context = applicationContext ?: return
        if (!value) {
            synchronized(lock) { events.clear() }
            executor.execute {
                synchronized(writeLock) {
                    runCatching { diagnosticDirectory(context).deleteRecursively() }
                }
            }
            return
        }

        executor.execute {
            if (enabled && consentGeneration.get() == generation) loadHistory(context, generation)
        }
        record("INFO", "diagnostics", "consent", "local_diagnostics_enabled")
    }

    override fun onNetworkIssue(category: String, statusCode: Int?, durationMs: Long) {
        val status = statusCode?.let { " status=$it" }.orEmpty()
        record("WARN", "network", category, "network_issue duration_ms=$durationMs$status")
    }

    /** Messages should be fixed technical labels, not user-, source-, or network-provided text. */
    fun record(
        severity: String,
        component: String,
        category: String,
        message: String,
    ) {
        if (!enabled || !isCategoryEnabled(severity, component, category)) return
        val generation = consentGeneration.get()
        val event = createEvent(
            severity = severity,
            component = component,
            category = category,
            message = message,
        )
        addToMemory(event)
        val context = applicationContext ?: return
        executor.execute {
            if (enabled && consentGeneration.get() == generation) persist(context, event, generation)
        }
    }

    /** Called only from the installed uncaught exception handler and only while consent is active. */
    fun recordFatal(throwable: Throwable) {
        if (!enabled || !crashReportsEnabled) return
        val generation = consentGeneration.get()
        val event = createEvent(
            severity = "FATAL",
            component = "process",
            category = "uncaught_exception",
            message = "unhandled_${throwable.javaClass.simpleName.take(60).ifBlank { "Throwable" }}",
            exception = runCatching { DiagnosticSanitizer.exceptionInfo(throwable) }.getOrNull(),
        )
        addToMemory(event)
        val context = applicationContext ?: return
        // A fatal process may terminate before the background writer runs. The record is small,
        // consent-gated, private to noBackupFilesDir and contains no throwable message or URLs.
        runCatching { persist(context, event, generation) }
    }

    fun snapshot(): List<DiagnosticEvent> = if (!enabled) {
        emptyList()
    } else {
        synchronized(lock) { events.filter { isCategoryEnabled(it.severity, it.component, it.category) } }
    }

    fun clear() {
        enabled = false
        consentGeneration.incrementAndGet()
        synchronized(lock) { events.clear() }
        applicationContext?.let { context ->
            executor.execute {
                synchronized(writeLock) {
                    runCatching { diagnosticDirectory(context).deleteRecursively() }
                }
            }
        }
    }

    private fun isCategoryEnabled(severity: String, component: String, category: String): Boolean = when {
        severity.equals("FATAL", ignoreCase = true) || category == "uncaught_exception" -> crashReportsEnabled
        component == "database_migration" || category in setOf("startup", "migration_step", "migration_wait") -> performanceReportsEnabled
        component == "network" || severity.equals("ERROR", ignoreCase = true) -> errorReportsEnabled
        else -> true
    }

    private fun createEvent(
        severity: String,
        component: String,
        category: String,
        message: String,
        exception: DiagnosticException? = null,
    ) = DiagnosticEvent(
        timestampUtc = Instant.now().toString(),
        elapsedMs = ((System.nanoTime() - processStartedNanos) / 1_000_000).coerceAtLeast(0),
        severity = DiagnosticSanitizer.safeLabel(severity, "INFO").uppercase(),
        component = DiagnosticSanitizer.safeLabel(component),
        category = DiagnosticSanitizer.safeLabel(category),
        message = DiagnosticSanitizer.sanitize(message, 300),
        exception = exception,
    )

    private fun addToMemory(event: DiagnosticEvent) {
        synchronized(lock) {
            events.addLast(event)
            while (events.size > MAX_MEMORY_EVENTS) events.removeFirst()
        }
    }

    private fun diagnosticDirectory(context: Context) = File(context.noBackupFilesDir, "mekuri-diagnostics")

    private fun loadHistory(context: Context, generation: Long) {
        val files = listOf(File(diagnosticDirectory(context), "events.previous.jsonl"), File(diagnosticDirectory(context), "events.jsonl"))
        val restored = files.asSequence()
            .filter(File::isFile)
            .flatMap { file ->
                runCatching { file.readLines(Charsets.UTF_8).asSequence() }.getOrDefault(emptySequence())
            }
            .mapNotNull { line -> runCatching { json.decodeFromString<DiagnosticEvent>(line) }.getOrNull() }
            .toList()
            .takeLast(MAX_MEMORY_EVENTS)
        if (enabled && consentGeneration.get() == generation) {
            synchronized(lock) {
                val newEvents = events.toList()
                events.clear()
                (restored + newEvents).takeLast(MAX_MEMORY_EVENTS)
                    .forEach(events::addLast)
            }
        }
    }

    private fun persist(context: Context, event: DiagnosticEvent, generation: Long) {
        if (!enabled || consentGeneration.get() != generation) return
        val line = runCatching { json.encodeToString(event) }.getOrNull() ?: return
        if (line.toByteArray(Charsets.UTF_8).size > MAX_EVENT_BYTES) return
        val directory = diagnosticDirectory(context)
        synchronized(writeLock) {
            if (!enabled || consentGeneration.get() != generation) return
            if (!directory.exists() && !directory.mkdirs()) return
            val current = File(directory, "events.jsonl")
            val previous = File(directory, "events.previous.jsonl")
            val encoded = (line + "\n").toByteArray(Charsets.UTF_8)
            if (current.length() + encoded.size > MAX_FILE_BYTES) {
                if (previous.exists()) previous.delete()
                if (current.exists()) current.renameTo(previous)
            }
            runCatching {
                FileOutputStream(current, true).use { stream ->
                    stream.write(encoded)
                    stream.flush()
                }
            }
        }
    }
}

/** A provider-neutral seam. Production upload stays disabled until the owner configures a service. */
interface DiagnosticTransport {
    suspend fun submit(reportJson: String): DiagnosticSubmissionResult
}

sealed interface DiagnosticSubmissionResult {
    data object NotConfigured : DiagnosticSubmissionResult
    data object Submitted : DiagnosticSubmissionResult
    data class Failed(val category: String) : DiagnosticSubmissionResult
}

object UnconfiguredDiagnosticTransport : DiagnosticTransport {
    override suspend fun submit(reportJson: String): DiagnosticSubmissionResult =
        DiagnosticSubmissionResult.NotConfigured
}
// KMK <--
