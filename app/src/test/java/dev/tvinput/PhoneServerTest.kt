package dev.tvinput

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class PhoneServerTest {
    private val client = HttpClient.newHttpClient()

    private fun send(url: URI, text: String, token: String = url.fragment,
                     source: String = "http://${url.authority}", body: ByteArray = text.encodeToByteArray()): Int {
        val request = HttpRequest.newBuilder(url.resolve("/input"))
            .timeout(Duration.ofSeconds(4))
            .header("Origin", source)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "text/plain;charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build()
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    @Test(timeout = 15000)
    fun failedEditorClosesTheSessionWithoutRetryingTheWrite() = runBlocking {
        val server = PhoneServer("127.0.0.1", "Input") { error("editor disconnected") }
        try {
            val url = URI(server.start())
            assertEquals(410, send(url, "movie"))
            assertEquals(false, withTimeout(2000) { server.result.await() })
            assertEquals(410, send(url, "again"))
        } finally {
            server.stop()
        }
    }

    @Test(timeout = 15000)
    fun onlyOneAuthorizedSubmissionReachesTheEditor() = runBlocking {
        val commits = mutableListOf<String>()
        val server = PhoneServer("127.0.0.1", "Input {{limit}}", 40) { commits.add(it) }
        try {
            val url = URI(server.start())
            val origin = "http://${url.authority}"
            val get = HttpRequest.newBuilder(URI(origin)).GET().build()
            assertEquals("Input 40", client.send(get, HttpResponse.BodyHandlers.ofString()).body())
            assertEquals(403, send(url, "wrong session", token = "old"))
            assertEquals(403, send(url, "wrong site", source = "https://example.org"))
            assertEquals(400, send(url, "two\nlines"))
            assertEquals(400, send(url, "two\u2028lines"))
            assertEquals(400, send(url, "a\u202eb"))
            assertEquals(400, send(url, "x".repeat(39) + "🎬"))
            assertEquals(400, send(url, "", body = byteArrayOf(0xe4.toByte(), 0xb8.toByte())))
            val text = "沙丘 2: https://example.org/?a=1&b=2".padEnd(38) + "🎬"
            assertEquals(204, send(url, text))
            assertEquals(410, send(url, text))
            assertEquals(listOf(text), commits)
        } finally {
            server.stop()
        }
    }
}
