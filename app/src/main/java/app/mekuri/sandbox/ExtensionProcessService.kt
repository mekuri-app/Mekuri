package app.mekuri.sandbox

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import app.mekuri.sdk.SandboxExtensionV1
import app.mekuri.sdk.SandboxNetwork
import dalvik.system.InMemoryDexClassLoader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

// KMK -->
/**
 * Experimental one-shot isolated process. Not connected to an installer or source manager.
 * The host must verify code before sending it, authenticate the UID and revoke the network callback.
 */
class ExtensionProcessService : Service() {
    private val used = AtomicBoolean(false)
    private val binder = object : IExtensionProcess.Stub() {
        override fun getProcessUid(): Int = Process.myUid()

        override fun invoke(dex: ParcelFileDescriptor, request: String, network: IExtensionNetwork): String = try {
            val extension = loadExtension(dex, request)
            val response = extension.invoke(request, client(network))
            require(response.length <= MAX_RESPONSE_CHARS) { "Extension response too large" }
            response
        } catch (e: Exception) {
            throw IllegalStateException("Extension execution failed", e)
        }

        override fun writeMedia(
            dex: ParcelFileDescriptor,
            request: String,
            network: IExtensionNetwork,
            output: ParcelFileDescriptor,
        ) {
            var stream: ParcelFileDescriptor.AutoCloseOutputStream? = null
            try {
                val extension = loadExtension(dex, request)
                stream = ParcelFileDescriptor.AutoCloseOutputStream(output)
                extension.writeMedia(request, client(network), stream)
                stream.close()
            } catch (e: Exception) {
                try {
                    output.closeWithError("Sandbox media failed")
                } catch (_: Exception) { }
                throw IllegalStateException("Sandbox media failed", e)
            } finally {
                try {
                    stream?.close()
                } catch (_: IOException) { }
            }
        }
    }

    private fun loadExtension(dex: ParcelFileDescriptor, request: String): SandboxExtensionV1 {
        val code = ParcelFileDescriptor.AutoCloseInputStream(dex).use { input ->
            check(used.compareAndSet(false, true)) { "Extension process already used" }
            require(request.length <= MAX_REQUEST_CHARS) { "Extension request too large" }
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_DEX_BYTES) { "Extension code too large" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(code), classLoader)
        val entry = loader.loadClass(ENTRY_CLASS)
        check(entry.classLoader === loader) { "Invalid extension entry point" }
        return entry.getDeclaredConstructor().newInstance() as SandboxExtensionV1
    }

    private fun client(network: IExtensionNetwork) = object : SandboxNetwork {
        override fun get(url: String): ByteArray {
            val bytes = network.get(url)
            if (bytes.size > MAX_NETWORK_BYTES) throw IOException("Extension network response too large")
            return bytes
        }

        override fun open(url: String): InputStream = ParcelFileDescriptor.AutoCloseInputStream(network.open(url))
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        // One extension per process: never return a process containing old code to a pool.
        Process.killProcess(Process.myPid())
        return false
    }

    private companion object {
        const val ENTRY_CLASS = "app.mekuri.extension.EntryPoint"
        const val MAX_REQUEST_CHARS = 16 * 1024
        const val MAX_RESPONSE_CHARS = 64 * 1024
        const val MAX_DEX_BYTES = 8 * 1024 * 1024
        const val MAX_NETWORK_BYTES = 512 * 1024
    }
}
// KMK <--
