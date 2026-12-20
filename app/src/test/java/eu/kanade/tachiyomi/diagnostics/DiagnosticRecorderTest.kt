package eu.kanade.tachiyomi.diagnostics

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// KMK -->
class DiagnosticRecorderTest {

    @BeforeEach
    fun resetRecorder() {
        DiagnosticRecorder.clear()
        DiagnosticRecorder.setCategories(crashes = true, errors = true, performance = true)
    }

    @AfterEach
    fun cleanRecorder() {
        DiagnosticRecorder.clear()
    }

    @Test
    fun `does not record while diagnostics are disabled`() {
        DiagnosticRecorder.record("ERROR", "network", "test", "synthetic failure")

        DiagnosticRecorder.snapshot() shouldBe emptyList()
    }

    @Test
    fun `records only sanitized events after explicit enablement`() {
        DiagnosticRecorder.setEnabled(true)
        DiagnosticRecorder.record(
            "ERROR",
            "network",
            "test",
            "request https://private.example/library?title=secret reader@example.org",
        )

        val event = DiagnosticRecorder.snapshot().last()
        event.message shouldBe "request <url> <email>"
        event.message shouldNotContain "private.example"
        event.message shouldNotContain "secret"
    }

    @Test
    fun `category preferences filter matching events`() {
        DiagnosticRecorder.setCategories(crashes = true, errors = false, performance = true)
        DiagnosticRecorder.setEnabled(true)
        DiagnosticRecorder.record("ERROR", "network", "test", "synthetic failure")
        DiagnosticRecorder.record("INFO", "database_migration", "migration_step", "step_duration_ms=7")

        val categories = DiagnosticRecorder.snapshot().map { it.category }
        categories shouldNotContain "test"
        categories shouldContain "consent"
        categories shouldContain "migration_step"
        categories shouldHaveSize 2
    }

    @Test
    fun `revocation immediately clears in-memory history`() {
        DiagnosticRecorder.setEnabled(true)
        DiagnosticRecorder.record("INFO", "test", "before_revoke", "synthetic event")

        DiagnosticRecorder.setEnabled(false)

        DiagnosticRecorder.snapshot() shouldBe emptyList()
    }
}
// KMK <--
