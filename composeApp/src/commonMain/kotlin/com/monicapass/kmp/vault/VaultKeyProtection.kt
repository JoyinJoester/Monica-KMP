package com.monicapass.kmp.vault

/** Only the local file uses Argon2id. Portable backups keep the v1/v2 wire format. */
internal class VaultKeyProtection(private val crypto: VaultCrypto) {
    private val portablePurpose = "MONICA-KMP|PORTABLE-WRAP|3|HKDF-SHA256|AES-256-GCM".encodeToByteArray()

    fun derive(file: VaultFile, password: CharArray): ByteArray =
        if (file.sealedPortableWrap == null) crypto.deriveKey(password, file.salt, file.iterations)
        else crypto.deriveLocalKey(password, file.salt)

    fun unwrap(file: VaultFile, derived: ByteArray): ByteArray {
        val sealed = file.sealedPortableWrap
        val aad = if (sealed == null) portableAad(file.iterations) else localAad(file.iterations, sealed)
        return crypto.decrypt(derived, file.wrappedKey, aad)
    }

    fun portableWrap(password: String, vaultKey: ByteArray, snapshot: EncryptedPayload, iterations: Int): VaultFile {
        val salt = crypto.randomBytes(16)
        val chars = password.toCharArray()
        val derived = try { crypto.deriveKey(chars, salt, iterations) } finally { chars.fill(Char.MIN_VALUE) }
        return try {
            val wrapped = wrapAndVerify(derived, vaultKey, portableAad(iterations))
            VaultFile(iterations, salt, wrapped, snapshot)
        } finally { crypto.clear(derived) }
    }

    fun create(password: String, vaultKey: ByteArray, snapshot: EncryptedPayload): VaultFile {
        val portable = portableWrap(password, vaultKey, snapshot, crypto.defaultKdfIterations)
        return protect(portable, password, vaultKey)
    }

    fun rewrap(file: VaultFile, vaultKey: ByteArray, password: String, force: Boolean = false): VaultFile {
        if (!force && file.sealedPortableWrap != null) return file
        val iterations = maxOf(file.iterations, crypto.defaultKdfIterations)
        val portable = if (!force && file.iterations == iterations) file else {
            portableWrap(password, vaultKey, file.encryptedSnapshot, iterations).copy(questionRecovery = file.questionRecovery)
        }
        return protect(portable, password, vaultKey).copy(keyRecovery = file.keyRecovery)
    }

    // The portable wrapper is itself encrypted. It cannot serve as a parallel PBKDF2
    // unlock path in the local file, and unattended backup needs no cached password.
    private fun protect(portable: VaultFile, password: String, vaultKey: ByteArray): VaultFile {
        val salt = crypto.randomBytes(16)
        val chars = password.toCharArray()
        val derived = try { crypto.deriveLocalKey(chars, salt) } finally { chars.fill(Char.MIN_VALUE) }
        try {
            val transportKey = crypto.hkdfSha256(vaultKey, salt, portablePurpose)
            val bytes = portable.salt + portable.wrappedKey.nonce + portable.wrappedKey.ciphertext
            val sealed = try { wrapAndVerify(transportKey, bytes, portablePurpose) } finally {
                crypto.clear(transportKey)
                crypto.clear(bytes)
            }
            val wrapped = wrapAndVerify(derived, vaultKey, localAad(portable.iterations, sealed))
            return portable.copy(salt = salt, wrappedKey = wrapped, sealedPortableWrap = sealed)
        } finally { crypto.clear(derived) }
    }

    fun forExport(file: VaultFile, vaultKey: ByteArray): VaultFile {
        val sealed = checkNotNull(file.sealedPortableWrap)
        val transportKey = crypto.hkdfSha256(vaultKey, file.salt, portablePurpose)
        val bytes = try { crypto.decrypt(transportKey, sealed, portablePurpose) } finally { crypto.clear(transportKey) }
        return try {
            require(bytes.size == 76)
            VaultFile(file.iterations, bytes.copyOfRange(0, 16),
                EncryptedPayload(bytes.copyOfRange(16, 28), bytes.copyOfRange(28, 76)),
                file.encryptedSnapshot, file.questionRecovery)
        } finally { crypto.clear(bytes) }
    }

    private fun wrapAndVerify(key: ByteArray, plaintext: ByteArray, aad: ByteArray): EncryptedPayload {
        val wrapped = crypto.encrypt(key, plaintext, aad)
        val verified = crypto.decrypt(key, wrapped, aad)
        try { check(verified.contentEquals(plaintext)) } finally { crypto.clear(verified) }
        return wrapped
    }

    private fun portableAad(iterations: Int) =
        "MONICA-KMP|VAULT-KEY|1|PBKDF2-HMAC-SHA256|$iterations".encodeToByteArray()

    private fun localAad(iterations: Int, sealed: EncryptedPayload) =
        LocalVaultKdf.info() + "|PBKDF2-HMAC-SHA256|$iterations|".encodeToByteArray() + sealed.nonce + sealed.ciphertext
}
