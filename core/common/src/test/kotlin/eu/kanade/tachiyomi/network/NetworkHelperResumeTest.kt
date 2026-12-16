package eu.kanade.tachiyomi.network

import io.kotest.matchers.shouldBe
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

// KMK -->
class NetworkHelperResumeTest {

    @TempDir
    lateinit var dir: File

    private fun response(code: Int, body: String) = Response.Builder()
        .request(Request.Builder().url("https://example.org/app.apk").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 206) "Partial Content" else "OK")
        .body(body.toResponseBody())
        .build()

    private fun partialFile(content: String): File =
        File(dir, "update.apk").apply { writeText(content) }

    @Test
    fun `a 206 response is written after the bytes already downloaded`() {
        val file = partialFile("head")

        saveResponseToFile(response(206, "tail"), file, downloadedBytes = 4)

        file.readText() shouldBe "headtail"
    }

    @Test
    fun `a 200 response replaces the partial file when the server ignores Range`() {
        val file = partialFile("partial")

        saveResponseToFile(response(200, "whole file"), file, downloadedBytes = 7)

        file.readText() shouldBe "whole file"
    }

    @Test
    fun `a shorter 200 response leaves no bytes of the longer partial file`() {
        val file = partialFile("a longer partial file")

        saveResponseToFile(response(200, "new"), file, downloadedBytes = 22)

        file.readText() shouldBe "new"
    }
}
// KMK <--
