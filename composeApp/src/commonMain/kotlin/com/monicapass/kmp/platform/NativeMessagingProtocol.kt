package com.monicapass.kmp.platform

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class NativeMessagingRequest(
    val type: String,
    val requestId: String = "",
    val url: String? = null,
)

@Serializable
data class NativeMessagingResponse(
    val ok: Boolean,
    val requestId: String = "",
    val status: Int = 200,
    val body: String = "",
    val error: String? = null,
)

@Serializable
internal data class DesktopBridgeDescriptor(
    val version: Int = 1,
    val port: Int,
    val token: String,
    val expiresAtEpochMillis: Long,
)

internal object NativeMessagingJson {
    val instance = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
        explicitNulls = false
    }

    fun decodeRequest(bytes: ByteArray): NativeMessagingRequest = try {
        instance.decodeFromString(NativeMessagingRequest.serializer(), bytes.decodeToString())
    } catch (failure: SerializationException) {
        throw IllegalArgumentException("Invalid native messaging JSON")
    }

    fun encodeResponse(response: NativeMessagingResponse): ByteArray =
        instance.encodeToString(response).encodeToByteArray()
}

object NativeMessagingFrameCodec {
    const val MAX_FRAME_BYTES = 1024 * 1024

    fun encode(payload: ByteArray): ByteArray {
        require(payload.size <= MAX_FRAME_BYTES) { "Native message is too large" }
        val frame = ByteArray(4 + payload.size)
        frame[0] = payload.size.toByte()
        frame[1] = (payload.size ushr 8).toByte()
        frame[2] = (payload.size ushr 16).toByte()
        frame[3] = (payload.size ushr 24).toByte()
        payload.copyInto(frame, 4)
        return frame
    }

    fun decode(frame: ByteArray): ByteArray {
        require(frame.size >= 4) { "Native message frame is truncated" }
        val size = (frame[0].toInt() and 0xff) or
            ((frame[1].toInt() and 0xff) shl 8) or
            ((frame[2].toInt() and 0xff) shl 16) or
            ((frame[3].toInt() and 0xff) shl 24)
        require(size in 0..MAX_FRAME_BYTES) { "Native message frame length is invalid" }
        require(frame.size == size + 4) { "Native message frame length does not match payload" }
        return frame.copyOfRange(4, frame.size)
    }
}
