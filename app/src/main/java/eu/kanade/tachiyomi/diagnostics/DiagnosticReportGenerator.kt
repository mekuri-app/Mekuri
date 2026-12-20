package eu.kanade.tachiyomi.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Display
import eu.kanade.tachiyomi.BuildConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

// KMK -->
object DiagnosticReportGenerator {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun generate(
        context: Context,
        issueCategory: String,
        userDescription: String,
        manuallyRequestedException: Throwable? = null,
    ): String {
        val appContext = context.applicationContext
        val diagnosticsEnabled = DiagnosticRecorder.isEnabled
        val report = DiagnosticReport(
            schemaVersion = 1,
            createdAtUtc = Instant.now().toString(),
            issueCategory = DiagnosticSanitizer.safeLabel(issueCategory, "other"),
            userDescription = DiagnosticSanitizer.sanitize(userDescription, 1_000),
            application = applicationInfo(),
            device = deviceInfo(appContext),
            runtime = runtimeInfo(appContext),
            processExits = historicalExits(appContext),
            recentEvents = if (diagnosticsEnabled) DiagnosticRecorder.snapshot() else emptyList(),
            manuallyRequestedException = manuallyRequestedException?.let(DiagnosticSanitizer::exceptionInfo),
        )
        return json.encodeToString(report)
    }

    private fun applicationInfo(): Map<String, String> = linkedMapOf(
        "name" to "Mekuri",
        "package" to BuildConfig.APPLICATION_ID,
        "version_name" to BuildConfig.VERSION_NAME,
        "version_code" to BuildConfig.VERSION_CODE.toString(),
        "build_type" to BuildConfig.BUILD_TYPE,
        "build_identifier" to BuildConfig.COMMIT_COUNT,
        "source_revision" to BuildConfig.COMMIT_SHA,
        "build_time" to BuildConfig.BUILD_TIME,
        "release_channel" to when (BuildConfig.BUILD_TYPE) {
            "release" -> "stable"
            "preview" -> "beta_preview"
            "debug" -> "development"
            else -> BuildConfig.BUILD_TYPE
        },
        "active_abi" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "unavailable"),
        "process_bits" to if (Process.is64Bit()) "64" else "32",
        "previous_version" to "unavailable",
        "database_schema" to "unavailable_without_database_open",
    )

    private fun deviceInfo(context: Context): Map<String, String> {
        val memoryManager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { info ->
            runCatching { memoryManager?.getMemoryInfo(info) }
        }
        val displayMetrics = context.resources.displayMetrics
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val powerManager = context.getSystemService(PowerManager::class.java)
        val statFs = runCatching { android.os.StatFs(context.filesDir.absolutePath) }.getOrNull()
        val graphics = Build.SUPPORTED_ABIS.filter { it.contains("arm") || it.contains("x86") }

        return linkedMapOf(
            "manufacturer" to Build.MANUFACTURER,
            "brand" to Build.BRAND,
            "model" to Build.MODEL,
            "device_codename" to Build.DEVICE,
            "supported_abis" to Build.SUPPORTED_ABIS.joinToString(","),
            "cpu_cores" to Runtime.getRuntime().availableProcessors().toString(),
            "cpu_abi_family" to graphics.firstOrNull()?.substringBefore('-').orEmpty().ifBlank { "unavailable" },
            "android_release" to Build.VERSION.RELEASE,
            "android_api" to Build.VERSION.SDK_INT.toString(),
            "security_patch" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Build.VERSION.SECURITY_PATCH else "unavailable",
            "low_ram_device" to (memoryManager?.isLowRamDevice ?: false).toString(),
            "total_ram_bytes" to memory.totalMem.toString(),
            "available_ram_bytes" to memory.availMem.toString(),
            "low_memory_state" to memory.lowMemory.toString(),
            "application_memory_class_mb" to (memoryManager?.memoryClass ?: 0).toString(),
            "application_heap_used_bytes" to (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()).toString(),
            "application_heap_limit_bytes" to Runtime.getRuntime().maxMemory().toString(),
            "display_resolution_px" to "${displayMetrics.widthPixels}x${displayMetrics.heightPixels}",
            "display_density_dpi" to displayMetrics.densityDpi.toString(),
            "display_refresh_rate_hz" to (display?.refreshRate ?: 0f).toString(),
            "orientation" to orientation(context),
            "smallest_width_dp" to context.resources.configuration.smallestScreenWidthDp.toString(),
            "form_factor" to if (context.resources.configuration.smallestScreenWidthDp >= 600) "large_screen" else "handheld_or_compact",
            "font_scale" to context.resources.configuration.fontScale.toString(),
            "available_internal_storage_bytes" to (statFs?.availableBytes ?: 0L).toString(),
            "battery_saver" to (powerManager?.isPowerSaveMode ?: false).toString(),
            "thermal_status" to thermalStatus(powerManager),
            "gpu_capabilities" to "not_queried_to_avoid_startup_cost",
        )
    }

    private fun runtimeInfo(context: Context): Map<String, String> {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivityManager?.activeNetwork
        val capabilities = network?.let(connectivityManager::getNetworkCapabilities)
        val transports = buildList {
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("wifi")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("cellular")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("ethernet")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("vpn")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true) add("bluetooth")
        }
        return linkedMapOf(
            "process_uptime_ms" to (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()).coerceAtLeast(0).toString(),
            "diagnostics_consent_enabled" to DiagnosticRecorder.isEnabled.toString(),
            "network_available" to (capabilities != null).toString(),
            "network_transports" to transports.joinToString(",").ifBlank { "none_or_unavailable" },
            "network_validated" to (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false).toString(),
            "network_metered" to (connectivityManager?.isActiveNetworkMetered ?: false).toString(),
            "thermal_api" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "available" else "not_supported",
            "screen_configuration_ui_mode" to (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                .let { mode -> if (mode == android.content.res.Configuration.UI_MODE_NIGHT_YES) "dark" else "light_or_system_default" },
            "collection_mode" to "manual_report; no automatic upload configured",
        )
    }

    private fun historicalExits(context: Context): List<ProcessExitSummary> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 12)
                .mapNotNull { info ->
                    val reason = when (info.reason) {
                        ApplicationExitInfo.REASON_ANR -> "anr"
                        ApplicationExitInfo.REASON_CRASH -> "java_crash"
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native_crash"
                        ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
                        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "resource_limit"
                        ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
                        else -> return@mapNotNull null
                    }
                    ProcessExitSummary(
                        reason = reason,
                        timestampUtc = runCatching { Instant.ofEpochMilli(info.timestamp).toString() }.getOrDefault("unavailable"),
                        importance = importanceCategory(info.importance),
                    )
                }
        }.getOrDefault(emptyList())
    }

    private fun importanceCategory(importance: Int): String = when {
        importance <= 100 -> "foreground"
        importance <= 200 -> "visible_or_service"
        else -> "background"
    }

    private fun orientation(context: Context): String = when (context.resources.configuration.orientation) {
        android.content.res.Configuration.ORIENTATION_LANDSCAPE -> "landscape"
        android.content.res.Configuration.ORIENTATION_PORTRAIT -> "portrait"
        else -> "unknown"
    }

    private fun thermalStatus(powerManager: PowerManager?): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || powerManager == null) return "not_supported"
        return runCatching {
            when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "none"
                PowerManager.THERMAL_STATUS_LIGHT -> "light"
                PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
                else -> "unknown"
            }
        }.getOrDefault("unavailable")
    }
}
// KMK <--
