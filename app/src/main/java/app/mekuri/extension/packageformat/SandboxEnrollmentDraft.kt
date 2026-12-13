package app.mekuri.extension.packageformat

import app.mekuri.extension.network.ExtensionNetworkPolicy
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

// KMK -->
/** Untrusted form input. Parsing does not enroll trust or make a network request. */
internal data class SandboxEnrollmentDraft(
    val id: String,
    val indexUrl: String,
    val signatureUrl: String,
    val repositoryHosts: String,
    val publicKey: String,
) {
    /** The caller must display all fields and compare the fingerprint with an independent source. */
    fun prepare(): Prepared {
        require(SignedExtensionPackage.isValidId(id)) { "Invalid repository ID" }
        val hosts = parseHosts(repositoryHosts)
        val policy = ExtensionNetworkPolicy(hosts)
        policy.checkUrl(indexUrl)
        policy.checkUrl(signatureUrl)
        require(publicKey.length in 1..MAX_KEY_TEXT) { "Invalid public key length" }
        val encoded = Base64.getDecoder().decode(publicKey)
        require(encoded.size <= MAX_KEY_BYTES) { "Public key too large" }
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(encoded))
        require(key is RSAPublicKey && key.modulus.bitLength() in 2048..8192) { "Invalid repository key" }
        val repository = RepositoryTrustStore.Repository(id, indexUrl, signatureUrl, hosts, key)
        return Prepared(repository, RepositoryTrustStore.fingerprint(key))
    }

    data class Prepared(val repository: RepositoryTrustStore.Repository, val fingerprint: String)

    companion object {
        private const val MAX_KEY_TEXT = 4096
        private const val MAX_KEY_BYTES = 4096
        private const val MAX_HOST_TEXT = 8192

        /** Exact lower-case DNS names, one per line; no wildcards, URLs or implicit hosts. */
        fun parseHosts(value: String): Set<String> {
            require(value.length in 1..MAX_HOST_TEXT) { "Invalid hostname list" }
            val lines = value.lines().map { it.trim() }
            require(lines.none { it.isEmpty() } && lines.distinct().size == lines.size) { "Invalid hostname list" }
            return lines.toSet().also { ExtensionNetworkPolicy(it) }
        }
    }
}
// KMK <--
