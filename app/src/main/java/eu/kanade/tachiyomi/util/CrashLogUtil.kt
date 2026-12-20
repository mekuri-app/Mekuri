package eu.kanade.tachiyomi.util

import android.content.Context
import android.os.Build
import eu.kanade.tachiyomi.BuildConfig
// KMK -->
import eu.kanade.tachiyomi.diagnostics.DiagnosticReportGenerator
// KMK <--
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.WebViewUtil
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.lang.withUIContext
import java.time.OffsetDateTime
import java.time.ZoneId

class CrashLogUtil(
    private val context: Context,
) {

    // KMK -->
    /** Creates a minimized, user-requested report; never exports system-wide Logcat or extension inventories. */
    suspend fun dumpLogs(exception: Throwable? = null) = withNonCancellableContext {
        try {
            val file = withContext(Dispatchers.IO) {
                context.createFileInCacheDir("mekuri-diagnostic-report.json").apply {
                    writeText(
                        DiagnosticReportGenerator.generate(
                            context = context,
                            issueCategory = "crash",
                            userDescription = "",
                            manuallyRequestedException = exception,
                        ),
                        Charsets.UTF_8,
                    )
                }
            }
            context.startActivity(file.getUriCompat(context).toShareIntent(context, "application/json"))
        } catch (e: Throwable) {
            withUIContext { context.toast("Failed to create diagnostic report") }
        }
    }
    // KMK <--

    fun getDebugInfo(): String {
        return """
            App ID: ${BuildConfig.APPLICATION_ID}
            App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.COMMIT_SHA}, ${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TIME})
            Build version: ${BuildConfig.COMMIT_COUNT}
            Android version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}; build ${Build.DISPLAY})
            Device brand: ${Build.BRAND}
            Device manufacturer: ${Build.MANUFACTURER}
            Device name: ${Build.DEVICE} (${Build.PRODUCT})
            Device model: ${Build.MODEL}
            WebView: ${WebViewUtil.getVersion(context)}
            Current time: ${OffsetDateTime.now(ZoneId.systemDefault())}
        """.trimIndent()
    }
}
