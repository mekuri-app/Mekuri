package eu.kanade.tachiyomi.util

import android.content.Context
import eu.kanade.tachiyomi.util.system.WebViewUtil
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.jupiter.api.Test

class CrashLogUtilTest {
    @Test
    fun `basic debug info includes the WebView version`() {
        val context = mockk<Context>()
        mockkObject(WebViewUtil)
        try {
            every { WebViewUtil.getVersion(context) } returns "Test WebView"
            CrashLogUtil(context).getDebugInfo().contains("Test WebView") shouldBe true
        } finally {
            unmockkObject(WebViewUtil)
        }
    }
}
