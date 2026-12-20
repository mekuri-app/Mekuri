package eu.kanade.tachiyomi.diagnostics

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

// KMK -->
class DiagnosticSanitizerTest {

    @Test
    fun `redacts URLs, credentials, emails, paths, and opaque tokens`() {
        val secretToken = "a".repeat(48)
        val sanitized = DiagnosticSanitizer.sanitize(
            "Request https://private.example/manga?chapter=secret, " +
                "Authorization: Bearer secret-token-123, email reader@example.org, " +
                "file /data/user/0/app.mekka/files/private.db and $secretToken",
        )

        sanitized shouldNotContain "private.example"
        sanitized shouldNotContain "secret-token-123"
        sanitized shouldNotContain "reader@example.org"
        sanitized shouldNotContain "/data/user"
        sanitized shouldNotContain secretToken
        sanitized shouldBe "Request <url>, Authorization=<redacted>, email <email>, file <path> and <redacted>"
    }

    @Test
    fun `safe labels contain only bounded identifier characters`() {
        DiagnosticSanitizer.safeLabel("Tracking Provider: AniList / MyAnimeList") shouldBe "tracking_provider__anilist___myanimelist"
        DiagnosticSanitizer.safeLabel("💥") shouldBe "unknown"
    }

    @Test
    fun `exception metadata excludes throwable message and non-app stack frames`() {
        val failure = IllegalStateException("private title https://secret.example")
        failure.stackTrace = arrayOf(
            StackTraceElement("eu.kanade.reader.Reader", "decode", "Reader.kt", 42),
            StackTraceElement("com.extension.SecretSource", "fetch", "Source.kt", 7),
        )

        val report = DiagnosticSanitizer.exceptionInfo(failure)

        report.type shouldBe "IllegalStateException"
        report.message shouldBe "Exception messages are omitted to protect private content."
        report.frames shouldBe listOf("Reader.decode:42")
        report.causes shouldBe emptyList()
    }
}
// KMK <--
