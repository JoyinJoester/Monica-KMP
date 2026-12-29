package com.monicapass.kmp.browser

import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.platform.desktopSecureSecretStore
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

/** Dedicated launcher target: stdout is exclusively framed native messages. */
internal class BrowserNativeHost(
    private val origins: Set<String>,
    private val secrets: SecureSecretStore = desktopSecureSecretStore(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun run(input: InputStream, output: OutputStream, origin: String): Int {
        if (origin !in origins) return 2
        val descriptor = runCatching { runBlocking {
            secrets.withSecret(BrowserNativeProtocol.DESCRIPTOR_ALIAS) { bytes ->
                bytes?.let { BrowserNativeProtocol.json.decodeFromString<BrowserNativeDescriptor>(it.decodeToString(throwOnInvalidSequence = true)) }
            }
        } }.getOrNull() ?: return 3
        if (descriptor.version != 2 || descriptor.port !in 1..65535 || descriptor.token.length != 43 ||
            descriptor.expiresAtMillis <= nowMillis()) return 3
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", descriptor.port), 3_000)
                socket.tcpNoDelay = true
                val hello = buildJsonObject { put("version", 2); put("origin", origin); put("token", descriptor.token) }.toString().encodeToByteArray()
                try { BrowserNativeFrames.write(socket.getOutputStream(), hello) } finally { hello.fill(0) }
                val inputEnded = AtomicBoolean(false)
                val feeder = Thread({
                    try {
                        while (!socket.isClosed) {
                            val bytes = BrowserNativeFrames.read(input)
                            if (bytes == null) {
                                inputEnded.set(true)
                                break
                            }
                            try { BrowserNativeFrames.write(socket.getOutputStream(), bytes) } finally { bytes.fill(0) }
                        }
                    } catch (_: Exception) { }
                    finally { runCatching { socket.close() } }
                }, "monica-browser-stdin").apply { isDaemon = true; start() }
                try {
                    while (!socket.isClosed) {
                        val bytes = try {
                            BrowserNativeFrames.read(socket.getInputStream()) ?: break
                        } catch (failure: SocketException) {
                            // A normal browser disconnect closes the socket under this blocking read.
                            if (inputEnded.get()) break
                            throw failure
                        }
                        try { BrowserNativeFrames.write(output, bytes) } finally { bytes.fill(0) }
                    }
                } finally { socket.close(); feeder.interrupt() }
                0
            }
        } catch (_: Exception) { 3 }
    }
}

/** Filled with the pinned KMP extension identity before the adapter is enabled. */
internal object KmpBrowserExtensionIdentity { val allowedOrigins: Set<String> = setOf("chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/") }

fun main(args: Array<String>) {
    val origin = args.firstOrNull().orEmpty()
    val result = BrowserNativeHost(KmpBrowserExtensionIdentity.allowedOrigins).run(System.`in`, System.out, origin)
    if (result != 0) System.err.println("Monica browser connection is unavailable.")
    kotlin.system.exitProcess(result)
}
