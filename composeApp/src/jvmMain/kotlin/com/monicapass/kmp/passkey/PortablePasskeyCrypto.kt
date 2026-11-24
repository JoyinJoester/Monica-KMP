package com.monicapass.kmp.passkey

import com.monicapass.kmp.domain.VaultPasskey
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

internal class PortableKeyMaterial(val privatePkcs8: String, val publicSpki: String, val cose: ByteArray) {
    override fun toString() = "PortableKeyMaterial(<redacted>)"
}

internal interface PortablePasskeyCryptography {
    fun generate(): PortableKeyMaterial
    fun validate(record: VaultPasskey)
    fun sign(record: VaultPasskey, data: ByteArray): ByteArray
}

/** Explicit software P-256 keys. No foreign handle is interpreted as private key material. */
internal object PortablePasskeyCrypto : PortablePasskeyCryptography {
    private val parameters = AlgorithmParameters.getInstance("EC").apply {
        init(ECGenParameterSpec("secp256r1"))
    }.getParameterSpec(ECParameterSpec::class.java)

    override fun generate(): PortableKeyMaterial {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val privateBytes = pair.private.encoded
        val publicBytes = pair.public.encoded
        return try {
            PortableKeyMaterial(encode(privateBytes), encode(publicBytes), cose(pair.public as ECPublicKey))
        } finally { privateBytes.fill(0); publicBytes.fill(0) }
    }

    override fun validate(record: VaultPasskey) {
        require(record.passkeyMode == VaultPasskey.MODE_SOFTWARE_ES256 && record.publicKeyAlgorithm == -7 &&
            record.privateKeyReference.isBlank() && (record.isBackupEligible || !record.isBackedUp) && record.signCount == 0L) { "Unsupported passkey material" }
        withKeys(record) { privateKey, publicKey ->
            // A real signature proves correspondence; matching curve names alone cannot do this.
            val challenge = PasskeyWebAuthn.randomCredentialId()
            try {
                val proof = Signature.getInstance("SHA256withECDSA").run { initSign(privateKey); update(challenge); sign() }
                require(Signature.getInstance("SHA256withECDSA").run { initVerify(publicKey); update(challenge); verify(proof) }) {
                    "Passkey public and private keys do not match"
                }
            } finally { challenge.fill(0) }
        }
    }

    override fun sign(record: VaultPasskey, data: ByteArray): ByteArray {
        validate(record)
        return withKeys(record) { privateKey, _ ->
            Signature.getInstance("SHA256withECDSA").run { initSign(privateKey); update(data); sign() }
        }
    }

    fun coseForRecord(record: VaultPasskey): ByteArray = withKeys(record) { _, publicKey -> cose(publicKey) }

    private fun <T> withKeys(record: VaultPasskey, block: (ECPrivateKey, ECPublicKey) -> T): T {
        val privateBytes = decode(checkNotNull(record.privateKeyPkcs8))
        val publicBytes = try { decode(record.publicKey) } catch (failure: Throwable) { privateBytes.fill(0); throw failure }
        try {
            val factory = KeyFactory.getInstance("EC")
            val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(privateBytes)) as? ECPrivateKey ?: error("Invalid EC private key")
            val publicKey = factory.generatePublic(X509EncodedKeySpec(publicBytes)) as? ECPublicKey ?: error("Invalid EC public key")
            val canonicalPrivate = privateKey.encoded
            val canonicalPublic = publicKey.encoded
            try { require(canonicalPrivate.contentEquals(privateBytes) && canonicalPublic.contentEquals(publicBytes)) { "Non-canonical key encoding" } }
            finally { canonicalPrivate.fill(0); canonicalPublic.fill(0) }
            require(isP256(privateKey.params) && isP256(publicKey.params) && privateKey.s.signum() > 0 && privateKey.s < parameters.order) {
                "Only P-256 keys are supported"
            }
            return block(privateKey, publicKey)
        } finally { privateBytes.fill(0); publicBytes.fill(0) }
    }

    private fun isP256(value: ECParameterSpec): Boolean = value.curve == parameters.curve &&
        value.generator == parameters.generator && value.order == parameters.order && value.cofactor == parameters.cofactor

    private fun cose(key: ECPublicKey) = PasskeyWebAuthn.createCoseEs256PublicKey(unsigned(key.w.affineX), unsigned(key.w.affineY))
    private fun unsigned(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        require(value.signum() >= 0 && value.bitLength() <= 256) { "Invalid EC coordinate" }
        return bytes.takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }
    }
    private fun encode(value: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    private fun decode(value: String): ByteArray {
        require(value.length in 1..8192 && value.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid key encoding" }
        val bytes = Base64.getUrlDecoder().decode(value)
        require(bytes.size <= 4096 && encode(bytes) == value) { "Invalid key encoding" }
        return bytes
    }
}
