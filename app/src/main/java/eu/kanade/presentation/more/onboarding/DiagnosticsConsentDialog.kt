package eu.kanade.presentation.more.onboarding

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK -->
@Composable
fun DiagnosticsConsentDialog(
    onDismissRequest: () -> Unit,
    onAllow: () -> Unit,
    onDecline: () -> Unit,
) {
    var showDetails by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.diagnostics_consent_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(KMR.strings.diagnostics_consent_message))
                TextButton(onClick = { showDetails = !showDetails }) {
                    Text(stringResource(KMR.strings.diagnostics_consent_learn_more))
                }
                if (showDetails) {
                    Text(stringResource(KMR.strings.diagnostics_consent_details))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) {
                Text(stringResource(KMR.strings.diagnostics_deny))
            }
        },
        confirmButton = {
            TextButton(onClick = onAllow) {
                Text(stringResource(KMR.strings.diagnostics_allow))
            }
        },
    )
}
// KMK <--
