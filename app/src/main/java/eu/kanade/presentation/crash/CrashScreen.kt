package eu.kanade.presentation.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.tachiyomi.diagnostics.DiagnosticReportGenerator
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.toShareIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.InfoScreen
import java.io.File

// KMK -->
@Composable
fun CrashScreen(
    exception: Throwable?,
    onRestartClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var report by remember { mutableStateOf<String?>(null) }
    var reportError by remember { mutableStateOf(false) }

    InfoScreen(
        icon = Icons.Outlined.BugReport,
        headingText = stringResource(MR.strings.crash_screen_title),
        subtitleText = stringResource(MR.strings.crash_screen_description, stringResource(MR.strings.app_name)),
        acceptText = stringResource(KMR.strings.diagnostics_report_generate),
        onAcceptClick = {
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        DiagnosticReportGenerator.generate(
                            context = context,
                            issueCategory = "crash",
                            userDescription = "",
                            manuallyRequestedException = exception,
                        )
                    }
                }
                result.onSuccess {
                    report = it
                    reportError = false
                }.onFailure {
                    Toast.makeText(context, context.stringResource(KMR.strings.diagnostics_report_failed), Toast.LENGTH_SHORT).show()
                }
            }
        },
        rejectText = stringResource(MR.strings.crash_screen_restart_application),
        onRejectClick = onRestartClick,
    ) {
        Box(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Text(
                text = exception?.javaClass?.simpleName ?: stringResource(MR.strings.crash_screen_title),
                modifier = Modifier.padding(all = MaterialTheme.padding.small),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    report?.let { reportText ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text(stringResource(KMR.strings.diagnostics_report_preview)) },
            text = {
                Column {
                    Text(stringResource(KMR.strings.diagnostics_consent_details))
                    if (reportError) Text(stringResource(KMR.strings.diagnostics_report_failed))
                    SelectionContainer {
                        Text(
                            text = reportText,
                            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Mekuri diagnostic report", reportText))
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
                            val file = runCatching {
                                withContext(Dispatchers.IO) {
                                    File(context.cacheDir, "mekuri-crash-report-${System.currentTimeMillis()}.json")
                                        .apply { writeText(reportText, Charsets.UTF_8) }
                                }
                            }
                            file.onSuccess {
                                runCatching {
                                    context.startActivity(it.getUriCompat(context).toShareIntent(context, "application/json"))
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
}
// KMK <--

@PreviewLightDark
@Composable
private fun CrashScreenPreview() {
    TachiyomiPreviewTheme {
        CrashScreen(exception = RuntimeException("Dummy")) {}
    }
}
