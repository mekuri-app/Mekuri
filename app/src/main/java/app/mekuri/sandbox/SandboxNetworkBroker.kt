package app.mekuri.sandbox

import android.os.ParcelFileDescriptor
import app.mekuri.extension.network.ScopedExtensionNetwork
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

// KMK -->
/** Per-session UID-checked callback. Streams use bounded workers, reliable pipes and fail on partial output. */
internal class SandboxNetworkBroker(private val session: ScopedExtensionNetwork) : IExtensionNetwork.Stub(), AutoCloseable {
    private val lock = Any()
    private var closed = false
    private val writers = mutableSetOf<ParcelFileDescriptor>()
    private val executor = ThreadPoolExecutor(
        4,
        4,
        0,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(4),
        { task -> Thread(task, "sandbox-network-stream").apply { isDaemon = true } },
    )

    override fun get(url: String): ByteArray = try {
        session.get(url)
    } catch (_: IOException) {
        throw SecurityException("Sandbox network request failed")
    } catch (_: IllegalArgumentException) {
        throw SecurityException("Sandbox network request denied")
    }

    override fun open(url: String): ParcelFileDescriptor {
        val transfer = try {
            session.prepareTransfer(url)
        } catch (_: IOException) {
            throw SecurityException("Sandbox network request failed")
        }
        val (read, write) = ParcelFileDescriptor.createReliablePipe()
        synchronized(lock) {
            if (closed) {
                read.close()
                write.close()
                throw SecurityException("Sandbox network permission revoked")
            }
            writers.add(write)
            try {
                executor.execute { stream(write, transfer) }
            } catch (_: RejectedExecutionException) {
                writers.remove(write)
                read.close()
                write.close()
                throw SecurityException("Sandbox network stream limit reached")
            }
        }
        return read
    }

    private fun stream(write: ParcelFileDescriptor, transfer: (java.io.OutputStream) -> Unit) {
        var output: ParcelFileDescriptor.AutoCloseOutputStream? = null
        try {
            output = ParcelFileDescriptor.AutoCloseOutputStream(write)
            transfer(output)
            output.close()
        } catch (_: Exception) {
            try {
                write.closeWithError("Sandbox network stream failed")
            } catch (_: Exception) { }
        } finally {
            try {
                output?.close()
            } catch (_: Exception) { }
            synchronized(lock) { writers.remove(write) }
        }
    }

    override fun close() {
        val pending = synchronized(lock) {
            if (closed) return
            closed = true
            writers.toList().also { writers.clear() }
        }
        session.revoke()
        pending.forEach { pipe ->
            try {
                pipe.closeWithError("Sandbox network permission revoked")
            } catch (_: Exception) { }
        }
        executor.shutdownNow()
    }
}
// KMK <--
