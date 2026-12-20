package eu.kanade.tachiyomi.network

import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

// KMK -->
/** Receives only categorized network failures; request URLs, headers, and bodies are never exposed. */
fun interface DiagnosticNetworkReporter {
    fun onNetworkIssue(category: String, statusCode: Int?, durationMs: Long)
}

object NoopDiagnosticNetworkReporter : DiagnosticNetworkReporter {
    override fun onNetworkIssue(category: String, statusCode: Int?, durationMs: Long) = Unit
}

internal class DiagnosticNetworkEventListener(
    private val reporter: DiagnosticNetworkReporter,
) : EventListener() {
    private var startedAtNanos = 0L

    override fun callStart(call: Call) {
        startedAtNanos = System.nanoTime()
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        val code = response.code
        val category = when {
            code == 401 || code == 403 -> "http_authentication"
            code == 408 -> "http_timeout"
            code == 429 -> "http_rate_limited"
            code >= 500 -> "http_server_error"
            else -> return
        }
        report(category, code)
    }

    override fun callFailed(call: Call, ioe: IOException) {
        if (call.isCanceled()) return
        val causes = generateSequence<Throwable>(ioe) { it.cause }.take(8).toList()
        val category = when {
            causes.any { it is UnknownHostException } -> "dns_failure"
            causes.any { it is SSLException } -> "tls_failure"
            causes.any { it is SocketTimeoutException || it is InterruptedIOException } -> "network_timeout"
            else -> "network_io_failure"
        }
        report(category, null)
    }

    private fun report(category: String, statusCode: Int?) {
        val elapsedMs = if (startedAtNanos == 0L) {
            0L
        } else {
            ((System.nanoTime() - startedAtNanos) / 1_000_000).coerceAtLeast(0)
        }
        runCatching { reporter.onNetworkIssue(category, statusCode, elapsedMs) }
    }
}
// KMK <--
