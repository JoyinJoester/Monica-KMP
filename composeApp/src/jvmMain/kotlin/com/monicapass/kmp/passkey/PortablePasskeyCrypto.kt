package com.monicapass.kmp.passkey

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.passkey.hardware.cbor
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.util.PrivateKeyFactory
import org.bouncycastle.jcajce.interfaces.MLDSAPrivateKey
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.util.BigIntegers
import java.security.*
import java.security.interfaces.*
import java.security.spec.*
import java.util.Base64

internal class PortableKeyMaterial(val privatePkcs8: String, val publicSpki: String, val cose: ByteArray) {
    override fun toString() = "PortableKeyMaterial(<redacted>)"
}

internal interface PortablePasskeyCryptography {
    fun generate(algorithm: Int = -7): PortableKeyMaterial
    fun validate(record: VaultPasskey)
    fun sign(record: VaultPasskey, data: ByteArray): ByteArray
}

internal enum class PasskeyStorage { LOCAL, MDBX, BITWARDEN }

internal object PortablePasskeyCrypto : PortablePasskeyCryptography {
    private val provider by lazy { BouncyCastleProvider() }
    private class MlDsa(val name: String, val oid: org.bouncycastle.asn1.ASN1ObjectIdentifier,
                        val publicSize: Int, val signatureSize: Int)
    private val ml = mapOf(
        -48 to MlDsa("ML-DSA-44", NISTObjectIdentifiers.id_ml_dsa_44, 1312, 2420),
        -49 to MlDsa("ML-DSA-65", NISTObjectIdentifiers.id_ml_dsa_65, 1952, 3309),
        -50 to MlDsa("ML-DSA-87", NISTObjectIdentifiers.id_ml_dsa_87, 2592, 4627),
    )
    private fun curve(alg: Int) = ECGenParameterSpec(when (alg) {
        -7 -> "secp256r1"
        -35, -51 -> "secp384r1"
        else -> error("Unsupported EC algorithm")
    })

    private fun generator(alg: Int): KeyPairGenerator = when (alg) {
        -7, -35, -51 -> KeyPairGenerator.getInstance("EC").apply { initialize(curve(alg)) }
        -257 -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        else -> KeyPairGenerator.getInstance(ml.getValue(alg).name, provider)
    }
    private fun signature(alg: Int): Signature = when (alg) {
        -7 -> Signature.getInstance("SHA256withECDSA")
        -35, -51 -> Signature.getInstance("SHA384withECDSA")
        -257 -> Signature.getInstance("SHA256withRSA")
        // The pure FIPS 204 services default to an empty context.
        else -> Signature.getInstance(ml.getValue(alg).name, provider)
    }
    private fun factory(alg: Int): KeyFactory = when (alg) {
        -7, -35, -51 -> KeyFactory.getInstance("EC")
        -257 -> KeyFactory.getInstance("RSA")
        else -> KeyFactory.getInstance(ml.getValue(alg).name, provider)
    }

    fun select(offered: List<Int>, target: PasskeyStorage): Int = offered.firstOrNull { alg ->
        alg in VaultPasskey.SOFTWARE_ALGORITHMS && (target != PasskeyStorage.BITWARDEN || alg == -7 || alg == -35) &&
            runCatching { generator(alg); factory(alg); signature(alg) }.isSuccess
    } ?: throw IllegalArgumentException("No requested algorithm is supported by the selected storage")

    override fun generate(algorithm: Int): PortableKeyMaterial {
        val pair = generator(algorithm).generateKeyPair()
        val bytes = pair.private.encoded
        return try {
            PortableKeyMaterial(encode(bytes), encode(pair.public.encoded), cose(algorithm, pair.public))
        } finally { bytes.fill(0) }
    }

    override fun validate(record: VaultPasskey) {
        val challenge = PasskeyWebAuthn.randomCredentialId()
        try { sign(record, challenge) } finally { challenge.fill(0) }
    }

    override fun sign(record: VaultPasskey, data: ByteArray): ByteArray = withKeys(record) { privateKey, publicKey ->
        val alg = record.publicKeyAlgorithm
        val proof = signature(alg).run { initSign(privateKey); update(data); sign() }
        ml[alg]?.let { require(proof.size == it.signatureSize) }
        require(signature(alg).run { initVerify(publicKey); update(data); verify(proof) }) { "Passkey pair mismatch" }
        proof
    }

    fun coseForRecord(record: VaultPasskey): ByteArray = withKeys(record) { _, public -> cose(record.publicKeyAlgorithm, public) }

    private fun <T> withKeys(record: VaultPasskey, block: (PrivateKey, PublicKey) -> T): T {
        val alg = record.publicKeyAlgorithm
        require(record.software && (record.passkeyMode != VaultPasskey.MODE_SOFTWARE_ES256 || alg == -7) &&
            record.privateKeyReference.isBlank() && (record.isBackupEligible || !record.isBackedUp) &&
            record.signCount in 0..0xffff_ffffL) { "Unsupported passkey material" }
        val encoded = requireNotNull(record.privateKeyPkcs8)
        val bytes = decode(encoded)
        try {
            val pair = derive(alg, bytes)
            val stored = decode(record.publicKey)
            require(stored.contentEquals(pair.public.encoded) || stored.contentEquals(cose(alg, pair.public))) {
                "Public key does not match the registered algorithm and private key"
            }
            return block(pair.private, pair.public)
        } finally { bytes.fill(0) }
    }

    fun derivePublic(alg: Int, pkcs8: String): String {
        val bytes = decode(pkcs8)
        return try { encode(derive(alg, bytes).public.encoded) } finally { bytes.fill(0) }
    }

    private fun derive(alg: Int, bytes: ByteArray): KeyPair {
        val info = PrivateKeyInfo.getInstance(bytes)
        val der = info.getEncoded("DER")
        try { require(bytes.contentEquals(der)) { "Invalid PKCS#8 DER" } } finally { der.fill(0) }
        val factory = factory(alg)
        val key = factory.generatePrivate(PKCS8EncodedKeySpec(bytes))
        val public = when (alg) {
            -7, -35, -51 -> {
                val expected = AlgorithmParameters.getInstance("EC").apply { init(curve(alg)) }
                    .getParameterSpec(ECParameterSpec::class.java)
                require(key is ECPrivateKey && key.params.curve == expected.curve && key.params.generator == expected.generator &&
                    key.params.order == expected.order && key.params.cofactor == expected.cofactor &&
                    key.s.signum() > 0 && key.s < expected.order) { "Passkey curve mismatch" }
                val params = PrivateKeyFactory.createKey(info) as ECPrivateKeyParameters
                val point = params.parameters.g.multiply(key.s).normalize()
                val spec = ECPoint(point.affineXCoord.toBigInteger(), point.affineYCoord.toBigInteger())
                factory.generatePublic(ECPublicKeySpec(spec, expected))
            }
            -257 -> {
                require(key is RSAPrivateCrtKey && key.modulus.bitLength() in 2048..8192 &&
                    info.privateKeyAlgorithm.algorithm.id == "1.2.840.113549.1.1.1")
                factory.generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
            }
            else -> {
                val variant = ml.getValue(alg)
                require(info.privateKeyAlgorithm.algorithm == variant.oid && info.privateKeyAlgorithm.parameters == null &&
                    key is MLDSAPrivateKey && key.parameterSpec.name == variant.name)
                key.publicKey
            }
        }
        if (info.hasPublicKey()) require(info.publicKeyData.octets.contentEquals(SubjectPublicKeyInfo.getInstance(public.encoded).publicKeyData.octets))
        return KeyPair(public, key)
    }

    private fun cose(alg: Int, public: PublicKey) = cbor {
        map {
            when (public) {
                is ECPublicKey -> {
                    val size = if (alg == -7) 32 else 48
                    1 to 2
                    3 to alg
                    (-1) to (if (size == 32) 1 else 2)
                    (-2) to BigIntegers.asUnsignedByteArray(size, public.w.affineX)
                    (-3) to BigIntegers.asUnsignedByteArray(size, public.w.affineY)
                }
                is RSAPublicKey -> {
                    1 to 3
                    3 to alg
                    (-1) to BigIntegers.asUnsignedByteArray(public.modulus)
                    (-2) to BigIntegers.asUnsignedByteArray(public.publicExponent)
                }
                else -> {
                    val info = SubjectPublicKeyInfo.getInstance(public.encoded)
                    val variant = ml.getValue(alg)
                    require(info.algorithm.algorithm == variant.oid && info.algorithm.parameters == null)
                    val raw = info.publicKeyData.octets
                    require(raw.size == variant.publicSize)
                    1 to 7
                    3 to alg
                    (-1) to raw
                }
            }
        }
    }

    private fun encode(value: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    private fun decode(value: String): ByteArray {
        require(value.length in 1..16384)
        val bytes = Base64.getUrlDecoder().decode(value)
        if (encode(bytes) != value) {
            bytes.fill(0)
            error("Invalid key encoding")
        }
        return bytes
    }
}
