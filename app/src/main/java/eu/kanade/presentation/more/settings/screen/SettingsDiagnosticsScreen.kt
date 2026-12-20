package eu.kanade.presentation.more.settings.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.tachiyomi.core.security.PrivacyPreferences
import eu.kanade.tachiyomi.diagnostics.DiagnosticReportGenerator
// KMK -->
import eu.kanade.tachiyomi.diagnostics.DiagnosticRecorder
// KMK <--
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

// KMK -->
object SettingsDiagnosticsScreen : SearchableSettings {
    @Suppress("unused")
    private fun readResolve(): Any = SettingsDiagnosticsScreen

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = KMR.strings.pref_category_diagnostics

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val privacyPreferences = remember { Injekt.get<PrivacyPreferences>() }
        val enabled by privacyPreferences.diagnosticsEnabled.collectAsState()
        var showCategoryPicker by rememberSaveable { mutableStateOf(false) }
        var showPrivacyDetails by rememberSaveable { mutableStateOf(false) }
        var showComposer by rememberSaveable { mutableStateOf(false) }
        var reportCategory by rememberSaveable { mutableStateOf("other") }
        var reportDescription by remember { mutableStateOf("") }
        var reportPreview by remember { mutableStateOf<String?>(null) }
        var generating by rememberSaveable { mutableStateOf(false) }
        var reportError by rememberSaveable { mutableStateOf(false) }

        val categories = listOf(
            "crash" to KMR.strings.diagnostics_category_crash,
            "freeze" to KMR.strings.diagnostics_category_freeze,
            "performance" to KMR.strings.diagnostics_category_performance,
            "startup" to KMR.strings.diagnostics_category_startup,
            "reader" to KMR.strings.diagnostics_category_reader,
            "tracking" to KMR.strings.diagnostics_category_tracking,
            "extension" to KMR.strings.diagnostics_category_extension,
            "download" to KMR.strings.diagnostics_category_download,
            "other" to KMR.strings.diagnostics_category_other,
        )

        val items = buildList {
            add(
                Preference.PreferenceItem.SwitchPreference(
                    preference = privacyPreferences.diagnosticsEnabled,
                    title = stringResource(KMR.strings.pref_diagnostics_enabled),
                    subtitle = stringResource(KMR.strings.pref_diagnostics_enabled_summary),
                    onValueChanged = { value ->
                        privacyPreferences.diagnosticsConsent.set(
                            if (value) PrivacyPreferences.CONSENT_ALLOWED else PrivacyPreferences.CONSENT_DECLINED,
                        )
                        DiagnosticRecorder.setEnabled(value)
                        true
                    },
                ),
            )
            add(
                Preference.PreferenceItem.SwitchPreference(
                    preference = privacyPreferences.diagnosticCrashReports,
                    title = stringResource(KMR.strings.pref_diagnostics_crashes),
                    enabled = enabled,
                    onValueChanged = { value ->
                        DiagnosticRecorder.setCategories(
                            crashes = value,
                            errors = privacyPreferences.diagnosticErrorReports.get(),
                            performance = privacyPreferences.diagnosticPerformanceReports.get(),
                        )
                        true
                    },
                ),
            )
            add(
                Preference.PreferenceItem.SwitchPreference(
                    preference = privacyPreferences.diagnosticErrorReports,
                    title = stringResource(KMR.strings.pref_diagnostics_errors),
                    enabled = enabled,
                    onValueChanged = { value ->
                        DiagnosticRecorder.setCategories(
                            crashes = privacyPreferences.diagnosticCrashReports.get(),
                            errors = value,
                            performance = privacyPreferences.diagnosticPerformanceReports.get(),
                        )
                        true
                    },
                ),
            )
            add(
                Preference.PreferenceItem.SwitchPreference(
                    preference = privacyPreferences.diagnosticPerformanceReports,
                    title = stringResource(KMR.strings.pref_diagnostics_performance),
                    enabled = enabled,
                    onValueChanged = { value ->
                        DiagnosticRecorder.setCategories(
                            crashes = privacyPreferences.diagnosticCrashReports.get(),
                            errors = privacyPreferences.diagnosticErrorReports.get(),
                            performance = value,
                        )
                        true
                    },
                ),
            )
            add(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.diagnostics_view_details),
                    subtitle = stringResource(KMR.strings.diagnostics_consent_details),
                    onClick = { showPrivacyDetails = true },
                ),
            )
            add(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.diagnostics_report_generate),
                    subtitle = stringResource(KMR.strings.diagnostics_report_generate_summary),
                    onClick = { showCategoryPicker = true },
                ),
            )
            add(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.diagnostics_upload_unconfigured),
                    enabled = false,
                ),
            )
        }

        if (showPrivacyDetails) {
            AlertDialog(
                onDismissRequest = { showPrivacyDetails = false },
                title = { Text(stringResource(KMR.strings.diagnostics_view_details)) },
                text = { Text(stringResource(KMR.strings.diagnostics_consent_details)) },
                confirmButton = {
                    TextButton(onClick = { showPrivacyDetails = false }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_ok))
                    }
                },
            )
        }

        if (showCategoryPicker) {
            AlertDialog(
                onDismissRequest = { showCategoryPicker = false },
                title = { Text(stringResource(KMR.strings.diagnostics_report_category)) },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        categories.forEach { (id, label) ->
                            TextButton(
                                onClick = {
                                    reportCategory = id
                                    showCategoryPicker = false
                                    showComposer = true
                                },
                            ) {
                                Text(stringResource(label))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCategoryPicker = false }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        if (showComposer) {
            AlertDialog(
                onDismissRequest = { if (!generating) showComposer = false },
                title = { Text(stringResource(KMR.strings.diagnostics_report_generate)) },
                text = {
                    Column {
                        Text(stringResource(KMR.strings.diagnostics_report_description_hint))
                        OutlinedTextField(
                            value = reportDescription,
                            onValueChange = { reportDescription = it.take(2_000) },
                            label = { Text(stringResource(KMR.strings.diagnostics_report_description)) },
                            minLines = 3,
                            maxLines = 6,
                        )
                        if (reportError) {
                            Text(stringResource(KMR.strings.diagnostics_report_failed))
                        }
                    }
                },
                dismissButton = {
                    TextButton(enabled = !generating, onClick = { showComposer = false }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !generating,
                        onClick = {
                            generating = true
                            reportError = false
                            scope.launch {
                                val generated = runCatching {
                                    withContext(Dispatchers.IO) {
                                        DiagnosticReportGenerator.generate(context, reportCategory, reportDescription)
                                    }
                                }
                                generating = false
                                generated.onSuccess {
                                    reportPreview = it
                                    showComposer = false
                                }.onFailure {
                                    reportError = true
                                }
                            }
                        },
                    ) {
                        Text(stringResource(KMR.strings.diagnostics_report_create))
                    }
                },
            )
        }

        reportPreview?.let { report ->
            AlertDialog(
                onDismissRequest = { reportPreview = null },
                title = { Text(stringResource(KMR.strings.diagnostics_report_preview)) },
                text = {
                    Column {
                        if (reportError) Text(stringResource(KMR.strings.diagnostics_report_failed))
                        SelectionContainer {
                            Text(
                                text = report,
                                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Mekuri diagnostic report", report))
                            Toast.makeText(context, context.stringResource(KMR.strings.diagnostics_report_copied), Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Text(stringResource(KMR.strings.diagnostics_report_copy))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val sharedFile = runCatching {
                                    withContext(Dispatchers.IO) {
                                        File(context.cacheDir, "mekuri-diagnostic-report-${System.currentTimeMillis()}.json")
                                            .apply { writeText(report, Charsets.UTF_8) }
                                    }
                                }
                                sharedFile.onSuccess { reportFile ->
                                    runCatching {
                                        context.startActivity(reportFile.getUriCompat(context).toShareIntent(context, "application/json"))
                                    }.onFailure {
                                        reportError = true
                                    }
                                }.onFailure {
                                    reportError = true
                                }
                            }
                        },
                    ) {
                        Text(stringResource(KMR.strings.diagnostics_report_share))
                    }
                },
            )
        }

        return listOf(
            Preference.PreferenceGroup(
                title = stringResource(KMR.strings.pref_category_diagnostics),
                preferenceItems = persistentListOf(*items.toTypedArray()),
            ),
        )
    }
}
// KMK <--
