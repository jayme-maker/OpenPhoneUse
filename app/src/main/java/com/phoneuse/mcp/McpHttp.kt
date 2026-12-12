package com.phoneuse.mcp

import com.phoneuse.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * The wire under [McpSurface], streamable HTTP on 127.0.0.1: every POST is one JSON-RPC message answered with
 * its reply (a notification with 202, anything else 405), one request per connection. A desktop agent reaches
 * the phone through `adb forward tcp:<port> tcp:<port>`; the service's debug receiver (DUMP permission, so adb
 * only) turns the surface on and off. Loopback-only, like the sign-in server in [com.phoneuse.auth].
 */
class McpHttp(private val surface: McpSurface, private val port: Int) {
    @Volatile private var socket: ServerSocket? = null

    /** The bound port once [open] ran (the chosen one for port 0), else the requested port. */
    val localPort: Int get() = socket?.localPort ?: port

    /** Binds 127.0.0.1:[port]; port 0 picks a free port. [serve] follows (it opens only when unset). */
    fun open() {
        if (socket != null) return
        socket = ServerSocket(port, BACKLOG, InetAddress.getByName("127.0.0.1"))
    }

    fun close() {
        socket?.close()
        socket = null
    }

    /** Answers requests until [close] or cancellation; the reads and writes run on the IO dispatcher. */
    suspend fun serve() = withContext(Dispatchers.IO) {
        open()
        val server = socket ?: return@withContext
        while (true) {
            currentCoroutineContext().ensureActive()
            server.soTimeout = POLL_MS // short slices, so a cancel is noticed while nothing arrives
            val client = try {
                server.accept()
            } catch (e: SocketTimeoutException) {
                continue
            } catch (e: IOException) {
                if (server.isClosed) return@withContext
                throw e
            }
            client.use { answer(it) }
        }
    }

    private suspend fun answer(client: Socket) {
        client.soTimeout = READ_TIMEOUT_MS
        val input = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = input.readLine() ?: return
        var length = 0
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("content-length", true)) length = line.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        // Only POST carries a message; GET (the server's stream) and DELETE (its session) may be refused.
        if (!requestLine.startsWith("POST ")) {
            respond(client, 405, "")
            return
        }
        if (length > MAX_BODY_BYTES) {
            respond(client, 400, "")
            return
        }
        val message = try {
            json.parseToJsonElement(readBody(input, length)) as? JsonObject
        } catch (e: Exception) {
            null
        }
        if (message == null) {
            respond(
                client,
                200,
                buildJsonObject {
                    put("jsonrpc", "2.0")
                    putJsonObject("error") { put("code", -32700); put("message", tr("The request is not JSON", "요청이 JSON이 아니에요")) }
                }.toString(),
            )
            return
        }
        val reply = surface.handle(message)
        if (reply == null) respond(client, 202, "") else respond(client, 200, reply.toString())
    }

    /** [length] characters of body as UTF-8 text (bytes read as ISO-8859-1 chars, then decoded), short at the end. */
    private fun readBody(input: BufferedReader, length: Int): String {
        val chars = CharArray(length)
        var got = 0
        while (got < length) {
            val n = input.read(chars, got, length - got)
            if (n < 0) break
            got += n
        }
        return String(String(chars, 0, got).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
    }

    private fun respond(client: Socket, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            405 -> "Method Not Allowed"
            else -> "Bad Request"
        }
        val head = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        try {
            client.getOutputStream().apply {
                write(head.toByteArray(Charsets.ISO_8859_1))
                write(bytes)
                flush()
            }
        } catch (e: IOException) { /* the client went away; nothing to do */ }
    }

    companion object {
        /** The port the service serves on unless DEBUG_MCP names another (--ei port). */
        const val DEFAULT_PORT = 9000

        private val json = Json { ignoreUnknownKeys = true }
        private const val BACKLOG = 1
        private const val POLL_MS = 250
        private const val READ_TIMEOUT_MS = 10_000

        /** Largest request body read; a bigger one is refused without buffering (a message runs to tens of KB). */
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
    }
}