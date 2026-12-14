package eu.kanade.tachiyomi.ui.browse.extension

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.mekuri.extension.packageformat.SandboxEnrollmentDraft
import app.mekuri.extension.packageformat.SandboxInstallationRegistry
import app.mekuri.extension.packageformat.TrustedSandboxRepositories
import app.mekuri.extension.source.SandboxEnvironment
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

// KMK -->
/** Debug-only entry point for testing the incomplete sandbox installer; not a release UI. */
internal class SandboxManagementScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        if (!BuildConfig.DEBUG || !ExtensionLoader.sandboxModeActive) {
            Text(stringResource(KMR.strings.mekuri_sandbox_unavailable_page))
            return
        }
        val context = LocalContext.current
        val environment = remember { SandboxEnvironment(context) }
        val scope = rememberCoroutineScope()
        val loadError = stringResource(KMR.strings.mekuri_sandbox_state_error)
        var repositories by remember { mutableStateOf<List<TrustedSandboxRepositories.RepositoryIdentity>>(emptyList()) }
        var grants by remember { mutableStateOf<List<SandboxInstallationRegistry.Grant>>(emptyList()) }
        var catalog by remember { mutableStateOf<TrustedSandboxRepositories.Catalog?>(null) }
        var busy by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        var addOpen by remember { mutableStateOf(false) }
        var review by remember { mutableStateOf<SandboxEnrollmentDraft.Prepared?>(null) }
        var selected by remember { mutableStateOf<TrustedSandboxRepositories.Selection?>(null) }
        var removeRepository by remember { mutableStateOf<String?>(null) }
        var removePackage by remember { mutableStateOf<String?>(null) }
        var id by remember { mutableStateOf("") }
        var indexUrl by remember { mutableStateOf("") }
        var signatureUrl by remember { mutableStateOf("") }
        var repositoryHosts by remember { mutableStateOf("") }
        var publicKey by remember { mutableStateOf("") }
        var fingerprintConfirmation by remember { mutableStateOf("") }
        var packageHosts by remember { mutableStateOf("") }

        suspend fun reload() {
            val state = runInterruptible(Dispatchers.IO) { environment.trustedRepositories() to environment.installationGrants() }
            repositories = state.first
            grants = state.second
        }

        fun perform(action: suspend () -> Unit) {
            if (busy) return
            busy = true
            failure = null
            scope.launch {
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure = (e.message ?: e.javaClass.simpleName).filterNot { it.isISOControl() }.take(240)
                } finally {
                    try {
                        reload()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (failure == null) failure = loadError
                    } finally {
                        busy = false
                    }
                }
            }
        }

        LaunchedEffect(Unit) { perform {} }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.mekuri_sandbox_debug_manager),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(KMR.strings.mekuri_sandbox_debug_warning), color = MaterialTheme.colorScheme.error)
                if (busy) CircularProgressIndicator()
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(
                    onClick = {
                        failure = null
                        addOpen = true
                    },
                    enabled = !busy,
                ) {
                    Text(stringResource(KMR.strings.mekuri_sandbox_add_repository))
                }
                Text(stringResource(KMR.strings.mekuri_sandbox_trusted_repositories), style = MaterialTheme.typography.titleMedium)
                repositories.forEach { repository ->
                    Text(repository.id, style = MaterialTheme.typography.titleSmall)
                    Text(repository.indexUrl)
                    Text(repository.signatureUrl)
                    Text(repository.allowedHosts.sorted().joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    Text(repository.fingerprint, style = MaterialTheme.typography.bodySmall)
                    TextButton(
                        enabled = !busy,
                        onClick = { perform { catalog = runInterruptible(Dispatchers.IO) { environment.catalog(repository.id) } } },
                    ) { Text(stringResource(KMR.strings.mekuri_sandbox_browse_catalog)) }
                    TextButton(enabled = !busy, onClick = { removeRepository = repository.id }) {
                        Text(stringResource(KMR.strings.mekuri_sandbox_revoke_repository))
                    }
                }
                catalog?.let { snapshot ->
                    Text("${stringResource(KMR.strings.mekuri_sandbox_catalog)}: ${snapshot.repository.id}", style = MaterialTheme.typography.titleMedium)
                    snapshot.index.packages.sortedBy { it.id }.forEach { entry ->
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                packageHosts = ""
                                selected = snapshot.select(entry.id)
                            },
                        ) { Text("${entry.id} · ${entry.version}") }
                    }
                }
                Text(stringResource(KMR.strings.mekuri_sandbox_installations), style = MaterialTheme.typography.titleMedium)
                grants.forEach { grant ->
                    Text("${grant.packageId} · ${grant.repositoryId}", style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(if (grant.active) KMR.strings.mekuri_sandbox_grant_recorded else KMR.strings.mekuri_sandbox_grant_pending))
                    Text(grant.hosts.sorted().joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = { removePackage = grant.packageId }) {
                        Text(stringResource(KMR.strings.mekuri_sandbox_revoke_package))
                    }
                }
            }
        }

        if (addOpen) {
            AlertDialog(
                onDismissRequest = { if (!busy) addOpen = false },
                title = { Text(stringResource(KMR.strings.mekuri_sandbox_add_repository)) },
                text = {
                    Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        FormField(id, { id = it }, stringResource(KMR.strings.mekuri_sandbox_repository_id))
                        FormField(indexUrl, { indexUrl = it }, stringResource(KMR.strings.mekuri_sandbox_index_url))
                        FormField(signatureUrl, { signatureUrl = it }, stringResource(KMR.strings.mekuri_sandbox_signature_url))
                        FormField(repositoryHosts, { repositoryHosts = it }, stringResource(KMR.strings.mekuri_sandbox_repository_hosts))
                        FormField(publicKey, { publicKey = it }, stringResource(KMR.strings.mekuri_sandbox_public_key))
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        val draft = SandboxEnrollmentDraft(id, indexUrl, signatureUrl, repositoryHosts, publicKey)
                        perform {
                            review = runInterruptible(Dispatchers.IO) { draft.prepare() }
                            fingerprintConfirmation = ""
                            addOpen = false
                        }
                    }) { Text(stringResource(KMR.strings.mekuri_sandbox_review)) }
                },
                dismissButton = { TextButton(enabled = !busy, onClick = { addOpen = false }) { Text(stringResource(MR.strings.action_cancel)) } },
            )
        }

        review?.let { prepared ->
            val repository = prepared.repository
            AlertDialog(
                onDismissRequest = { if (!busy) review = null },
                title = { Text(stringResource(KMR.strings.mekuri_sandbox_review_repository)) },
                text = {
                    Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Text(stringResource(KMR.strings.mekuri_sandbox_fingerprint_warning))
                        Text(repository.id)
                        Text(repository.indexUrl)
                        Text(repository.signatureUrl)
                        Text(repository.allowedHosts.sorted().joinToString("\n"))
                        Text(prepared.fingerprint, style = MaterialTheme.typography.titleSmall)
                        FormField(fingerprintConfirmation, { fingerprintConfirmation = it }, stringResource(KMR.strings.mekuri_sandbox_type_fingerprint))
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy && fingerprintConfirmation == prepared.fingerprint, onClick = {
                        val confirmed = fingerprintConfirmation
                        perform {
                            runInterruptible(Dispatchers.IO) { environment.enroll(repository, confirmed) }
                            review = null
                        }
                    }) { Text(stringResource(KMR.strings.mekuri_sandbox_trust)) }
                },
                dismissButton = { TextButton(enabled = !busy, onClick = { review = null }) { Text(stringResource(MR.strings.action_cancel)) } },
            )
        }

        selected?.let { selection ->
            AlertDialog(
                onDismissRequest = { if (!busy) selected = null },
                title = { Text(stringResource(KMR.strings.mekuri_sandbox_review_package)) },
                text = {
                    Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Text(stringResource(KMR.strings.mekuri_sandbox_package_warning))
                        Text(selection.repository.id)
                        Text(selection.repository.fingerprint)
                        Text(selection.packageEntry.id)
                        Text("${stringResource(KMR.strings.mekuri_sandbox_package_version)}: ${selection.packageEntry.version}")
                        Text(selection.packageEntry.sha256)
                        Text(selection.packageEntry.url)
                        FormField(packageHosts, { packageHosts = it }, stringResource(KMR.strings.mekuri_sandbox_package_hosts))
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy && packageHosts.isNotBlank(), onClick = {
                        val input = packageHosts
                        perform {
                            runInterruptible(Dispatchers.IO) {
                                environment.install(selection, SandboxEnrollmentDraft.parseHosts(input))
                            }
                            selected = null
                        }
                    }) { Text(stringResource(KMR.strings.mekuri_sandbox_install)) }
                },
                dismissButton = { TextButton(enabled = !busy, onClick = { selected = null }) { Text(stringResource(MR.strings.action_cancel)) } },
            )
        }

        removeRepository?.let { repositoryId ->
            RevokeDialog(repositoryId, busy, failure, { removeRepository = null }) {
                perform {
                    runInterruptible(Dispatchers.IO) { environment.revokeRepository(repositoryId) }
                    catalog = null
                    removeRepository = null
                }
            }
        }
        removePackage?.let { packageId ->
            RevokeDialog(packageId, busy, failure, { removePackage = null }) {
                perform {
                    runInterruptible(Dispatchers.IO) { environment.revokeInstallation(packageId) }
                    removePackage = null
                }
            }
        }
    }
}

@Composable
private fun FormField(value: String, onValueChange: (String) -> Unit, label: String) {
    OutlinedTextField(value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(), label = { Text(label) })
}

@Composable
private fun RevokeDialog(id: String, busy: Boolean, failure: String?, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(stringResource(KMR.strings.mekuri_sandbox_revoke_title)) },
        text = {
            Column {
                Text("${stringResource(KMR.strings.mekuri_sandbox_revoke_warning)}\n\n$id")
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = confirm) { Text(stringResource(KMR.strings.mekuri_sandbox_revoke)) } },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}
// KMK <--
