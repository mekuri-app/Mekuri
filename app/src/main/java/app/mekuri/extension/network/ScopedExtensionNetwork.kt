package app.mekuri.extension.network

import android.os.Binder
import android.os.Process
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

// KMK -->
/**
 * Per-process callback guard for an isolated extension. Do not share its network client with
 * another session: revocation permanently closes that client. Not yet wired to production IPC.
 */
internal class ScopedExtensionNetwork(
    private val expectedUid: Int,
    private val network: RestrictedExtensionNetwork,
    private val maxRequests: Int = 128,
    private val hostUid: Int = Process.myUid(),
    private val callingUid: () -> Int = Binder::getCallingUid,
) {
    private val lock = Any()
    private var active = true
    private var requests = 0

    init {
        require(expectedUid >= 0 && hostUid >= 0 && expectedUid != hostUid && maxRequests in 1..128)
    }

    fun get(url: String): ByteArray {
        authorize()
        val result = network.get(url, MAX_IPC_RESPONSE_BYTES)
        checkActive()
        return result
    }

    /** Authenticate on the Binder thread before handing the one-shot transfer to a worker. */
    fun prepareTransfer(url: String): (OutputStream) -> Unit {
        authorize()
        val used = AtomicBoolean(false)
        return { output ->
            check(used.compareAndSet(false, true)) { "Network transfer already used" }
            checkActive()
            network.transfer(url, output)
            checkActive()
        }
    }

    private fun authorize() {
        synchronized(lock) {
            if (!active) throw IOException("Extension network permission revoked")
            if (callingUid() != expectedUid) throw SecurityException("Unexpected extension process")
            if (requests >= maxRequests) throw IOException("Extension network quota exceeded")
            requests++
        }
    }

    private fun checkActive() {
        synchronized(lock) {
            if (!active) throw IOException("Extension network permission revoked")
        }
    }

    fun revoke() {
        synchronized(lock) { active = false }
        network.close()
    }

    private companion object {
        const val MAX_IPC_RESPONSE_BYTES = 512 * 1024
    }
}
// KMK <--
