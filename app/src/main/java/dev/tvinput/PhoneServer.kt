package dev.tvinput

import io.ktor.http.*
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import java.nio.charset.CharacterCodingException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal const val MAX_LENGTH = 1024

internal fun String.isSingleLine() = isNotBlank() && none {
    it.isISOControl() || it in '\u2028'..'\u202e' || it in '\u2066'..'\u2069'
}

/** One temporary listener per editor session. The QR secret never travels in a request URL. */
class PhoneServer(private val ip: String, page: String, limit: Int = MAX_LENGTH, commit: suspend (String) -> Boolean) {
    private val token = UUID.randomUUID().toString()
    private val claimed = AtomicBoolean()
    val result = CompletableDeferred<Boolean>()
    private val server = embeddedServer(CIO, host = ip, port = 0) {
        val html = page.replace("{{limit}}", limit.toString())
        routing {
            get("/") {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.response.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; form-action 'self'")
                call.respondText(html, ContentType.Text.Html)
            }
            post("/input") {
                val request = call.request
                val host = "$ip:${request.local.localPort}"
                if (request.header(HttpHeaders.Host) != host || request.header(HttpHeaders.Origin) != "http://$host" ||
                    request.header(HttpHeaders.Authorization) != "Bearer $token") {
                    return@post call.respond(HttpStatusCode.Forbidden)
                }
                if (request.contentLength() !in 1L..4096L || request.header(HttpHeaders.TransferEncoding) != null ||
                    !request.contentType().match(ContentType.Text.Plain)) {
                    return@post call.respond(HttpStatusCode.BadRequest)
                }
                val text = try {
                    call.receive<ByteArray>().decodeToString(throwOnInvalidSequence = true)
                } catch (_: CharacterCodingException) {
                    return@post call.respond(HttpStatusCode.BadRequest)
                }
                if (text.length > limit || !text.isSingleLine()) {
                    return@post call.respond(HttpStatusCode.BadRequest)
                }
                if (!claimed.compareAndSet(false, true)) return@post call.respond(HttpStatusCode.Gone)
                var accepted = false
                try {
                    accepted = try {
                        commit(text)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: RuntimeException) {
                        // The editor may have disappeared mid-write. Never retry a claimed input.
                        false
                    }
                    call.respond(if (accepted) HttpStatusCode.NoContent else HttpStatusCode.Gone)
                } finally {
                    result.complete(accepted)
                }
            }
        }
    }

    suspend fun start(): String {
        server.start(wait = false)
        val port = server.engine.resolvedConnectors().single().port
        return "http://$ip:$port/#$token"
    }

    fun stop() = server.stop(250, 1000)
}
