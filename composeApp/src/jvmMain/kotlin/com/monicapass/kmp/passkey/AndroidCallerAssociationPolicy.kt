package com.monicapass.kmp.passkey

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Values must be extracted from CallingAppInfo and compared with PackageManager first. */
internal class AndroidCallerIdentity private constructor(val packageName: String, val certificateSha256: String) {
    val key: String get() = "$packageName:$certificateSha256"
    val nativeOrigin: String get() = "android:apk-key-hash:" + PasskeyWebAuthn.base64Url(
        certificateSha256.split(':').map { it.toInt(16).toByte() }.toByteArray())

    companion object {
        fun checked(packageName: String, reportedCertificates: List<ByteArray>, installedCertificates: List<ByteArray>): AndroidCallerIdentity {
            require(packageName.length in 3..255 && packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) { "Invalid calling package" }
            // No choice of an arbitrary signer/history element. Multiple current signers
            // require a separate policy; a single current rotated signer is accepted.
            require(reportedCertificates.size == 1 && installedCertificates.size == 1) { "Unsupported signing identity" }
            val reported = reportedCertificates.single()
            require(reported.size in 1..65_536 && reported.contentEquals(installedCertificates.single())) { "Calling certificate does not match installed app" }
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(reported).joinToString(":") { "%02X".format(it.toInt() and 255) }
            return AndroidCallerIdentity(packageName, fingerprint)
        }
    }
}

/** Proof constructed only after the distinct browser or native-app association checks. */
internal class AndroidPasskeyAssociation private constructor(
    val caller: AndroidCallerIdentity, val site: PasskeySite, val delegatedBrowser: Boolean,
) {
    companion object {
        fun browser(caller: AndroidCallerIdentity, androidXVerifiedOrigin: String, rpId: String, pins: String) =
            AndroidPasskeyAssociation(caller, AndroidCallerAssociationPolicy.browser(caller, androidXVerifiedOrigin, rpId, pins), true)
        fun nativeApp(caller: AndroidCallerIdentity, rpId: String, assetLinks: ByteArray) =
            AndroidPasskeyAssociation(caller, AndroidCallerAssociationPolicy.nativeApp(caller, rpId, assetLinks), false)
    }
}

/** Delegated web origins and native app origins have separate proof requirements. */
internal object AndroidCallerAssociationPolicy {
    const val MAX_ASSET_LINK_BYTES = 262_144
    private const val RELATION = "delegate_permission/common.get_login_creds"
    private val json = Json { isLenient = false }

    fun browser(identity: AndroidCallerIdentity, androidXVerifiedOrigin: String, rpId: String, pinsJson: String): PasskeySite {
        require(isPinned(identity, pinsJson)) { "Browser certificate is not trusted" }
        // androidXVerifiedOrigin must come from getOrigin(pinsJson), never getOrigin().
        return PasskeySitePolicy.validateWebOrigin(androidXVerifiedOrigin, rpId)
    }

    fun nativeApp(identity: AndroidCallerIdentity, rpId: String, assetLinks: ByteArray): PasskeySite {
        val canonical = PasskeySitePolicy.validateWebOrigin("https://$rpId", rpId).rpId
        require(assetLinks.size in 1..MAX_ASSET_LINK_BYTES) { "Invalid asset links size" }
        val statements = json.parseToJsonElement(assetLinks.decodeToString(throwOnInvalidSequence = true)) as? JsonArray
            ?: throw IllegalArgumentException("Expected asset links statements")
        require(statements.size <= 128) { "Too many asset links statements" }
        val matched = statements.any { value ->
            val statement = value as? JsonObject ?: return@any false
            val relation = statement["relation"] as? JsonArray ?: return@any false
            val target = statement["target"] as? JsonObject ?: return@any false
            val fingerprints = target["sha256_cert_fingerprints"] as? JsonArray ?: return@any false
            relation.size <= 32 && fingerprints.size <= 32 && relation.any { string(it) == RELATION } &&
                string(target["namespace"]) == "android_app" && string(target["package_name"]) == identity.packageName &&
                fingerprints.any { fingerprint(it) == identity.certificateSha256 }
        }
        require(matched) { "RP does not authorize this application certificate" }
        return PasskeySite(identity.nativeOrigin, canonical)
    }

    fun assetLinksUrl(rpId: String): String {
        val site = PasskeySitePolicy.validateWebOrigin("https://$rpId", rpId)
        return "https://${site.rpId}/.well-known/assetlinks.json"
    }

    private fun isPinned(identity: AndroidCallerIdentity, pinsJson: String): Boolean {
        require(pinsJson.length <= MAX_ASSET_LINK_BYTES) { "Invalid browser allowlist" }
        val apps = (json.parseToJsonElement(pinsJson) as? JsonObject)?.get("apps") as? JsonArray ?: return false
        return apps.any { value ->
            val app = value as? JsonObject ?: return@any false
            val info = app["info"] as? JsonObject ?: return@any false
            val signatures = info["signatures"] as? JsonArray ?: return@any false
            string(app["type"]) == "android" && string(info["package_name"]) == identity.packageName && signatures.any signatureMatch@ {
                val signature = it as? JsonObject ?: return@signatureMatch false
                string(signature["build"]) == "release" && fingerprint(signature["cert_fingerprint_sha256"]) == identity.certificateSha256
            }
        }
    }

    private fun string(value: kotlinx.serialization.json.JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun fingerprint(value: kotlinx.serialization.json.JsonElement?): String? = string(value)?.takeIf {
        it.matches(Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){31}"))
    }?.uppercase(java.util.Locale.ROOT)
}
