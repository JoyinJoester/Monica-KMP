package com.monicapass.kmp.passkey

import android.content.Context
import androidx.credentials.provider.CallingAppInfo
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object AndroidPasskeyOrigin {
    private val json = Json { ignoreUnknownKeys = true }

    fun resolve(
        context: Context,
        requestJson: String,
        rpId: String,
        callingAppInfo: CallingAppInfo?,
    ): String {
        val requested = runCatching {
            json.parseToJsonElement(requestJson).jsonObject["origin"]?.jsonPrimitive?.content
        }.getOrNull()?.trim().orEmpty()
        val calling = callingAppInfo?.origin?.trim().orEmpty()
        requested.takeIf { it.isNotBlank() }?.let { origin ->
            if (origin.startsWith("android:", ignoreCase = true)) {
                require(calling.isNotBlank() && origin == calling) { "Untrusted Android origin" }
                return origin
            }
            require(isHttpsHostAllowed(origin, rpId)) { "Origin does not match RP ID" }
            return origin
        }
        calling.takeIf { it.isNotBlank() }?.let { origin ->
            if (origin.startsWith("android:", ignoreCase = true) || isHttpsHostAllowed(origin, rpId)) {
                return origin
            }
            error("Calling origin does not match RP ID")
        }
        callingAppInfo?.let { info ->
            val signer = info.signingInfo.apkContentsSigners.firstOrNull()
                ?: error("Calling app has no signing certificate")
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(signer.toByteArray().inputStream())
            val hash = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            return "android:apk-key-hash:" + Base64.encodeToString(
                hash,
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
        }
        check(context.packageName.isNotBlank())
        error("Missing calling application identity")
    }

    private fun isHttpsHostAllowed(origin: String, rpId: String): Boolean = runCatching {
        val uri = URI(origin)
        val host = uri.host?.lowercase() ?: return false
        uri.scheme.equals("https", ignoreCase = true) && (host == rpId || host.endsWith(".$rpId"))
    }.getOrDefault(false)
}
