package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// KMK -->
class DownloadJobTest {

    @Test
    fun `worker remains active only while downloads and network are available`() {
        shouldKeepDownloadWorker(isStopped = false, downloaderRunning = true, networkAllowed = true) shouldBe true
        shouldKeepDownloadWorker(isStopped = true, downloaderRunning = true, networkAllowed = true) shouldBe false
        shouldKeepDownloadWorker(isStopped = false, downloaderRunning = false, networkAllowed = true) shouldBe false
        shouldKeepDownloadWorker(isStopped = false, downloaderRunning = true, networkAllowed = false) shouldBe false
    }
}
// KMK <--
