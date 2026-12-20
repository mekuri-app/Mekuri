package eu.kanade.tachiyomi.core.security

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class PrivacyPreferences(
    preferenceStore: PreferenceStore,
) {
    val crashlytics: Preference<Boolean> = preferenceStore.getBoolean("crashlytics", false)

    val analytics: Preference<Boolean> = preferenceStore.getBoolean("analytics", false)

    // Mekuri diagnostic capture is separate from legacy analytics/crash collection and stays off
    // until a user explicitly chooses Allow in the consent dialog or enables it in Settings.
    val diagnosticsEnabled: Preference<Boolean> = preferenceStore.getBoolean("mekuri_diagnostics_enabled", false)
    val diagnosticsConsent: Preference<Int> = preferenceStore.getInt("mekuri_diagnostics_consent", CONSENT_UNDECIDED)
    val diagnosticCrashReports: Preference<Boolean> = preferenceStore.getBoolean("mekuri_diagnostic_crashes", true)
    val diagnosticErrorReports: Preference<Boolean> = preferenceStore.getBoolean("mekuri_diagnostic_errors", true)
    val diagnosticPerformanceReports: Preference<Boolean> = preferenceStore.getBoolean("mekuri_diagnostic_performance", true)

    companion object {
        const val CONSENT_UNDECIDED = 0
        const val CONSENT_ALLOWED = 1
        const val CONSENT_DECLINED = 2
    }
}
