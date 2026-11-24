package com.monicapass.kmp.platform.keys

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual suspend fun generatePasswordSshKey(algorithm: String, bits: Int, comment: String): Map<String, String> = withContext(Dispatchers.Default) {
    require(algorithm in setOf("ED25519", "RSA"))
    val request = if (algorithm == "RSA") SshKeyGenerator.Request.Rsa(bits) else SshKeyGenerator.Request.Ed25519
    val key = SshKeyGenerator.generate(request, comment)
    mapOf("algorithm" to key.algorithm, "keySize" to key.keySize.toString(), "publicKeyOpenSsh" to key.publicKeyOpenSsh,
        "privateKeyOpenSsh" to key.privateKeyOpenSsh, "fingerprintSha256" to key.fingerprintSha256,
        "comment" to key.comment, "format" to key.format, "schema" to key.schema)
}

internal actual suspend fun generatePasswordGpgKey(request: PasswordGpgRequest): Map<String, String> = withContext(Dispatchers.Default) {
    val passphrase = request.passphrase.toCharArray()
    try { GpgKeyGenerator.generate(request.name, request.email, request.bits, request.validDays, passphrase).toFields() }
    finally { passphrase.fill('\u0000') }
}

internal actual suspend fun parsePasswordGpgKey(text: String): Map<String, String> = withContext(Dispatchers.Default) {
    GpgKeyGenerator.parse(text).toFields()
}

private fun GpgKeyGenerator.Key.toFields() = mapOf("publicKey" to publicKey, "privateKey" to privateKey, "fingerprint" to fingerprint, "userId" to userId)
