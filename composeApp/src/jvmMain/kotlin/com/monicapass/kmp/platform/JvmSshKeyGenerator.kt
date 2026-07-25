package com.monicapass.kmp.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.util.Base64

class JvmSshKeyGenerator : SshKeyGenerator {
    override val isAvailable: Boolean
        get() = runCatching { KeyPairGenerator.getInstance("RSA") }.isSuccess

    override suspend fun generate(request: SshKeyRequest): SshKeyResult = withContext(Dispatchers.Default) {
        when (request.algorithm) {
            SshKeyAlgorithm.RSA -> generateRsa(request)
            SshKeyAlgorithm.ED25519 -> runCatching { generateEd25519(request) }
                .getOrElse { generateRsa(request.copy(algorithm = SshKeyAlgorithm.RSA, rsaBits = 3072)) }
        }
    }

    private fun generateRsa(request: SshKeyRequest): SshKeyResult {
        val bits = request.rsaBits.coerceIn(2048, 4096)
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()
        val publicKey = pair.public as RSAPublicKey
        val blob = ByteArrayOutputStream().apply {
            writeSshString("ssh-rsa".encodeToByteArray())
            writeMpInt(publicKey.publicExponent)
            writeMpInt(publicKey.modulus)
        }.toByteArray()
        return result(
            algorithm = SshKeyAlgorithm.RSA,
            keySize = bits,
            keyType = "ssh-rsa",
            publicBlob = blob,
            privateEncoded = pair.private.encoded,
            comment = request.comment,
        )
    }

    private fun generateEd25519(request: SshKeyRequest): SshKeyResult {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = pair.public.encoded.takeLast(32).toByteArray()
        require(raw.size == 32) { "Invalid Ed25519 public key" }
        val blob = ByteArrayOutputStream().apply {
            writeSshString("ssh-ed25519".encodeToByteArray())
            writeSshString(raw)
        }.toByteArray()
        return result(
            algorithm = SshKeyAlgorithm.ED25519,
            keySize = 256,
            keyType = "ssh-ed25519",
            publicBlob = blob,
            privateEncoded = pair.private.encoded,
            comment = request.comment,
        )
    }

    private fun result(
        algorithm: SshKeyAlgorithm,
        keySize: Int,
        keyType: String,
        publicBlob: ByteArray,
        privateEncoded: ByteArray,
        comment: String,
    ): SshKeyResult {
        val publicBase64 = Base64.getEncoder().encodeToString(publicBlob)
        val fingerprint = Base64.getEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(publicBlob),
        )
        val privateBase64 = Base64.getMimeEncoder(64, "\n".encodeToByteArray()).encodeToString(privateEncoded)
        return SshKeyResult(
            algorithm = algorithm,
            keySize = keySize,
            publicKeyOpenSsh = "$keyType $publicBase64 ${comment.trim()}".trim(),
            privateKeyPem = "-----BEGIN PRIVATE KEY-----\n$privateBase64\n-----END PRIVATE KEY-----",
            fingerprintSha256 = "SHA256:$fingerprint",
        )
    }
}

private fun ByteArrayOutputStream.writeSshString(value: ByteArray) {
    writeInt(value.size)
    write(value)
}

private fun ByteArrayOutputStream.writeMpInt(value: BigInteger) {
    writeSshString(value.toByteArray())
}

private fun ByteArrayOutputStream.writeInt(value: Int) {
    write((value ushr 24) and 0xff)
    write((value ushr 16) and 0xff)
    write((value ushr 8) and 0xff)
    write(value and 0xff)
}
