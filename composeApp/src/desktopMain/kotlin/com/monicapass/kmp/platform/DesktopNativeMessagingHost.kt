package com.monicapass.kmp.platform

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class DesktopNativeMessagingHost(
    private val descriptorStore: SecureSecretStore = WindowsDpapiSecretStore(),
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) {
    fun run(input: InputStream, output: OutputStream, origin: String): Int {
        if (origin !in NativeMessagingOrigins.ALLOWED) {
            writeError(output, "origin_not_allowed")
            return 2
        }
        var handled = 0
        while (true) {
            val payload = readFrame(input) ?: break
            val response = runBlocking { handlePayload(payload, origin) }
            output.write(NativeMessagingFrameCodec.encode(NativeMessagingJson.encodeResponse(response)))
            output.flush()
            handled++
        }
        return handled
    }

    suspend fun handlePayload(payload: ByteArray, origin: String): NativeMessagingResponse {
        if (origin !in NativeMessagingOrigins.ALLOWED) {
            return NativeMessagingResponse(ok = false, status = 403, error = "origin_not_allowed")
        }
        val request = runCatching {
            NativeMessagingJson.decodeRequest(payload)
        }.getOrElse {
            return NativeMessagingResponse(ok = false, status = 400, error = "invalid_request")
        }
        if (request.type !in SUPPORTED_REQUESTS) {
            return NativeMessagingResponse(
                ok = false,
                requestId = request.requestId,
                status = 400,
                error = "unsupported_request",
            )
        }
        val descriptor = descriptorStore.get(DESCRIPTOR_ALIAS)?.let { bytes ->
            try {
                NativeMessagingJson.instance.decodeFromString(
                    DesktopBridgeDescriptor.serializer(),
                    bytes.decodeToString(),
                )
            } catch (_: Throwable) {
                null
            } finally {
                bytes.fill(0)
            }
        } ?: return NativeMessagingResponse(
            ok = false,
            requestId = request.requestId,
            status = 503,
            error = "desktop_bridge_unavailable",
        )
        if (
            descriptor.version != 1 ||
            descriptor.port !in 1..65535 ||
            descriptor.token.length < 32 ||
            descriptor.expiresAtEpochMillis <= nowEpochMillis()
        ) {
            return NativeMessagingResponse(
                ok = false,
                requestId = request.requestId,
                status = 423,
                error = "desktop_bridge_expired",
            )
        }
        if (request.type == "credentials" && (request.url.isNullOrBlank() || request.url.length > 2_048)) {
            return NativeMessagingResponse(
                ok = false,
                requestId = request.requestId,
                status = 400,
                error = "invalid_url",
            )
        }
        val route = if (request.type == "status") "/v1/status" else "/v1/credentials"
        val query = if (request.type == "credentials") {
            "url=" + URLEncoder.encode(request.url.orEmpty(), StandardCharsets.UTF_8)
        } else {
            null
        }
        return try {
            val target = buildString {
                append("http://127.0.0.1:")
                append(descriptor.port)
                append(route)
                if (query != null) append('?').append(query)
            }
            val connection = URI(target).toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            connection.setRequestProperty("Authorization", "Bearer ${descriptor.token}")
            connection.setRequestProperty("Origin", origin)
            val status = connection.responseCode
            val bodyStream = if (status >= 400) connection.errorStream else connection.inputStream
            val body = bodyStream?.use { readBounded(it) }.orEmpty()
            connection.disconnect()
            NativeMessagingResponse(
                ok = status in 200..299,
                requestId = request.requestId,
                status = status,
                body = body,
                error = if (status in 200..299) null else "bridge_request_failed",
            )
        } catch (_: Throwable) {
            NativeMessagingResponse(
                ok = false,
                requestId = request.requestId,
                status = 503,
                error = "desktop_bridge_unavailable",
            )
        }
    }

    private fun readFrame(input: InputStream): ByteArray? {
        val header = ByteArray(4)
        var offset = 0
        while (offset < header.size) {
            val count = input.read(header, offset, header.size - offset)
            if (count < 0) return if (offset == 0) null else throw IllegalArgumentException("Truncated native message header")
            offset += count
        }
        val size = (header[0].toInt() and 0xff) or
            ((header[1].toInt() and 0xff) shl 8) or
            ((header[2].toInt() and 0xff) shl 16) or
            ((header[3].toInt() and 0xff) shl 24)
        require(size in 0..NativeMessagingFrameCodec.MAX_FRAME_BYTES) { "Native message frame length is invalid" }
        val payload = ByteArray(size)
        var read = 0
        while (read < size) {
            val count = input.read(payload, read, size - read)
            if (count < 0) throw IllegalArgumentException("Truncated native message payload")
            read += count
        }
        return payload
    }

    private fun readBounded(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > NativeMessagingFrameCodec.MAX_FRAME_BYTES) throw IllegalArgumentException("Bridge response is too large")
            output.write(buffer, 0, count)
        }
        return output.toString(StandardCharsets.UTF_8)
    }

    private fun writeError(output: OutputStream, error: String) {
        output.write(NativeMessagingFrameCodec.encode(NativeMessagingJson.encodeResponse(
            NativeMessagingResponse(ok = false, status = 403, error = error),
        )))
        output.flush()
    }

    private companion object {
        const val DESCRIPTOR_ALIAS = "monica.browser.bridge.v1"
        val SUPPORTED_REQUESTS = setOf("status", "credentials")
    }
}

object NativeMessagingOrigins {
    val ALLOWED: Set<String> = setOf(
        "chrome-extension://dhocecodmplfgimajabbfokjbpdglnik",
        "chrome-extension://dhocecodmplfgimajabbfokjbpdglnik/",
        "moz-extension://monica-kmp@monicapass.com",
    )
}
