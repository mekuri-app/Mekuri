package eu.kanade.tachiyomi.diagnostics

import kotlinx.serialization.Serializable
import java.util.Locale

// KMK -->
@Serializable
data class DiagnosticEvent(
    val timestampUtc: String,
    val elapsedMs: Long,
    val severity: String,
    val component: String,
    val category: String,
    val message: String,
    val exception: DiagnosticException? = null,
)

@Serializable
data class DiagnosticException(
    val type: String,
    val causes: List<String>,
    val frames: List<String>,
    val message: String = "Exception messages are omitted to protect private content.",
)

@Serializable
data class DiagnosticReport(
    val schemaVersion: Int,
    val createdAtUtc: String,
    val issueCategory: String,
    val userDescription: String,
    val application: Map<String, String>,
    val device: Map<String, String>,
    val runtime: Map<String, String>,
    val processExits: List<ProcessExitSummary>,
    val recentEvents: List<DiagnosticEvent>,
    val manuallyRequestedException: DiagnosticException? = null,
)

@Serializable
data class ProcessExitSummary(
    val reason: String,
    val timestampUtc: String,
    val importance: String,
)
// KMK <--

/**
 * Sanitizes free-form text before it is written to a diagnostic report. Runtime events in the
 * recorder use fixed, developer-authored messages; this sanitizer is an additional safety net for
 * exception metadata and text the user explicitly enters in a manual report.
 */
// KMK -->
object DiagnosticSanitizer {
    private val url = Regex("(?i)\\b(?:https?|wss?)://[^\\s<>\\\"']+")
    private val email = Regex("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b")
    private val credential = Regex(
        "(?i)(authorization|bearer|token|access[_ -]?token|refresh[_ -]?token|password|passwd|cookie|set-cookie|api[_ -]?key|secret)[\\\"']?\\s*[:=]\\s*[\\\"']?(?:bearer\\s+)?[^\\s,;\\\"']+",
    )
    private val unixPath = Regex("(?<![A-Za-z0-9])/(?:data|storage|home|sdcard|mnt|Users)/[^\\s,;]+")
    private val windowsPath = Regex("(?i)\\b[A-Z]:\\\\[^\\s,;]+")
    private val longOpaqueValue = Regex("(?<![A-Za-z0-9])[A-Za-z0-9_-]{40,}(?![A-Za-z0-9])")

    fun sanitize(input: String, maxLength: Int = 500): String = input
        .replace(url, "<url>")
        .replace(email, "<email>")
        .replace(credential) { match -> "${match.groupValues[1]}=<redacted>" }
        .replace(unixPath, "<path>")
        .replace(windowsPath, "<path>")
        .replace(longOpaqueValue, "<redacted>")
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
        .take(maxLength)

    fun safeLabel(input: String, fallback: String = "unknown"): String {
        val normalized = input.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_.-]"), "_")
            .trim('_')
            .take(48)
        return normalized.ifBlank { fallback }
    }

    fun exceptionInfo(throwable: Throwable): DiagnosticException {
        val causes = generateSequence(throwable.cause) { it.cause }
            .take(5)
            .map { it.javaClass.simpleName.take(80).ifBlank { "Throwable" } }
            .toList()
        val frames = throwable.stackTrace
            .asSequence()
            .filter { frame ->
                frame.className.startsWith("eu.kanade.") ||
                    frame.className.startsWith("tachiyomi.") ||
                    frame.className.startsWith("mihon.") ||
                    frame.className.startsWith("java.") ||
                    frame.className.startsWith("kotlin.") ||
                    frame.className.startsWith("android.")
            }
            .take(40)
            .map { frame ->
                val className = frame.className.substringAfterLast('.').take(100)
                val methodName = frame.methodName.filter { it.isLetterOrDigit() || it == '_' }.take(80)
                "$className.$methodName:${frame.lineNumber.coerceAtLeast(0)}"
            }
            .toList()
        return DiagnosticException(
            type = throwable.javaClass.simpleName.take(80).ifBlank { "Throwable" },
            causes = causes,
            frames = frames,
        )
    }
}
// KMK <--
