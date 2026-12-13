package app.mekuri.extension.packageformat

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.util.Base64

class SandboxEnrollmentDraftTest {
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val draft = SandboxEnrollmentDraft(
        id = "example.repository",
        indexUrl = "https://example.com/index",
        signatureUrl = "https://example.com/signature",
        repositoryHosts = "example.com\ncdn.example.com",
        publicKey = Base64.getEncoder().encodeToString(key.public.encoded),
    )

    @Test
    fun `prepares an exact review without enrolling or normalizing input`() {
        val review = draft.prepare()
        review.repository.id shouldBe draft.id
        review.repository.indexUrl shouldBe draft.indexUrl
        review.repository.signatureUrl shouldBe draft.signatureUrl
        review.repository.allowedHosts shouldBe setOf("example.com", "cdn.example.com")
        review.repository.key.encoded.toList() shouldBe key.public.encoded.toList()
        review.fingerprint shouldBe RepositoryTrustStore.fingerprint(key.public)
    }

    @Test
    fun `rejects invalid keys urls and implicit or broad host grants`() {
        listOf(
            draft.copy(id = "../invalid"),
            draft.copy(indexUrl = "http://example.com/index"),
            draft.copy(signatureUrl = "https://unapproved.example/signature"),
            draft.copy(repositoryHosts = "example.com\n*.example.com"),
            draft.copy(repositoryHosts = "example.com\nexample.com"),
            draft.copy(repositoryHosts = "example.com\n"),
            draft.copy(repositoryHosts = "127.0.0.1"),
            draft.copy(publicKey = "not a key"),
            draft.copy(publicKey = "a".repeat(4097)),
        ).forEach { invalid -> assertThrows(Exception::class.java) { invalid.prepare() } }
    }

    @Test
    fun `rejects weak rsa keys and host list edge cases`() {
        val weak = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val weakDraft = draft.copy(publicKey = Base64.getEncoder().encodeToString(weak.public.encoded))
        assertThrows(IllegalArgumentException::class.java) { weakDraft.prepare() }
        assertThrows(IllegalArgumentException::class.java) { SandboxEnrollmentDraft.parseHosts("") }
        assertThrows(IllegalArgumentException::class.java) { SandboxEnrollmentDraft.parseHosts("EXAMPLE.com") }
        assertThrows(IllegalArgumentException::class.java) { SandboxEnrollmentDraft.parseHosts("https://example.com") }
        assertThrows(IllegalArgumentException::class.java) {
            SandboxEnrollmentDraft.parseHosts((1..33).joinToString("\n") { "site$it.example.com" })
        }
    }
}
