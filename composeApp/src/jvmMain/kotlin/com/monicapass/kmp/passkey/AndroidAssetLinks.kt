package com.monicapass.kmp.passkey

import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Exact RP HTTPS endpoint, no redirects/includes, no persistent authorization cache. */
internal object AndroidAssetLinks {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || !addresses.all(::isPublicAddress)) throw java.net.UnknownHostException("Asset links require a public RP address")
            }
        })
        .build()

    suspend fun fetch(rpId: String): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(AndroidCallerAssociationPolicy.assetLinksUrl(rpId)).get().build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use {
                    require(it.code == 200) { "Asset links unavailable" }
                    val body = requireNotNull(it.body) { "Missing asset links" }
                    val type = body.contentType()
                    require(type?.type == "application" && type.subtype == "json") { "Invalid asset links type" }
                    require(body.contentLength() <= AndroidCallerAssociationPolicy.MAX_ASSET_LINK_BYTES) { "Asset links too large" }
                    val source = body.source()
                    source.request(AndroidCallerAssociationPolicy.MAX_ASSET_LINK_BYTES.toLong() + 1)
                    require(source.buffer.size <= AndroidCallerAssociationPolicy.MAX_ASSET_LINK_BYTES) { "Asset links too large" }
                    source.readByteArray()
                } }
                if (continuation.isActive) result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

    internal fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) return false
        val bytes = address.address.map { it.toInt() and 255 }
        if (bytes.size == 16) return bytes[0] in 0x20..0x3f
        if (bytes.size != 4) return false
        val a = bytes[0]; val b = bytes[1]
        return a !in setOf(0, 10, 127) && a < 224 && !(a == 100 && b in 64..127) &&
            !(a == 169 && b == 254) && !(a == 172 && b in 16..31) &&
            !(a == 192 && b in setOf(0, 168)) && !(a == 198 && b in 18..19)
    }
}
