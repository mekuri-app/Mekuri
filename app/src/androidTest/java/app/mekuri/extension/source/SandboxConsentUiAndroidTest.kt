package app.mekuri.extension.source

import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.mekuri.extension.packageformat.RepositoryTrustStore
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.ui.browse.extension.SandboxManagementScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyPairGenerator
import java.util.Base64

@RunWith(AndroidJUnit4::class)
class SandboxConsentUiAndroidTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun repositoryEnrollmentRequiresAnExplicitMatchingFingerprint() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repositoryId = "test.ui.p${System.nanoTime()}"
        val trust = RepositoryTrustStore(File(context.noBackupFilesDir, "sandbox-extensions/trust"))
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().public
        val fingerprint = RepositoryTrustStore.fingerprint(key)
        try {
            compose.setContent { Navigator(SandboxManagementScreen()) }
            compose.waitUntil(timeoutMillis = 30_000) {
                compose.onAllNodes(hasText("Add sandbox repository") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Add sandbox repository").performClick()
            compose.onNodeWithText("Repository ID").performTextInput(repositoryId)
            compose.onNodeWithText("HTTPS index URL").performTextInput("https://example.com/index")
            compose.onNodeWithText("HTTPS signature URL").performTextInput("https://example.com/signature")
            compose.onNodeWithText("Repository download hosts, one exact hostname per line").performTextInput("example.com")
            compose.onNodeWithText("RSA public key, base64 X.509 DER").performScrollTo()
                .performTextInput(Base64.getEncoder().encodeToString(key.encoded))
            compose.onNodeWithText("Review", substring = false).performClick()
            compose.waitUntil(timeoutMillis = 30_000) {
                compose.onAllNodes(hasText("Trust repository")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Trust repository").assertIsNotEnabled()
            assertTrue(trust.ids().none { it == repositoryId })
            compose.onNodeWithText("Verified SHA-256 fingerprint").performScrollTo().performTextInput("0".repeat(64))
            compose.onNodeWithText("Trust repository").assertIsNotEnabled()
            assertTrue(trust.ids().none { it == repositoryId })
            compose.onNodeWithText("Verified SHA-256 fingerprint").performTextClearance()
            compose.onNodeWithText("Verified SHA-256 fingerprint").performTextInput(fingerprint)
            compose.waitUntil(timeoutMillis = 30_000) {
                compose.onAllNodes(hasText("Trust repository") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Trust repository").performClick()
            compose.waitUntil(timeoutMillis = 30_000) { repositoryId in trust.ids() }
            trust.withTrusted(repositoryId) { repository ->
                assertTrue(repository.allowedHosts == setOf("example.com"))
                assertTrue(RepositoryTrustStore.fingerprint(repository.key) == fingerprint)
            }
        } finally {
            trust.revoke(repositoryId)
            SandboxEnvironment.changed()
        }
    }
}
