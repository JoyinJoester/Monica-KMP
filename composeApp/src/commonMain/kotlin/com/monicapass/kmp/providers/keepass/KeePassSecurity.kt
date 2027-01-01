package com.monicapass.kmp.providers.keepass

enum class KeePassCipher(val label: String) { AES("AES-256"), CHACHA("ChaCha20"), TWOFISH("Twofish") }
enum class KeePassKdf(val label: String) { AES("AES-KDF"), ARGON_D("Argon2d"), ARGON_ID("Argon2id") }

data class KeePassSecurity(
    val version: Int,
    val cipher: KeePassCipher,
    val kdf: KeePassKdf,
    val rounds: Int,
    val memoryBytes: Long = 0,
    val parallelism: Int = 0,
    val hasPassword: Boolean,
    val hasKeyFile: Boolean,
) {
    val valid: Boolean get() = when (kdf) {
        KeePassKdf.AES -> rounds in 1..20_000_000 && memoryBytes == 0L && parallelism == 0
        else -> version == 4 && rounds in 1..32 && parallelism in 1..16 &&
            memoryBytes in (8L * parallelism * 1024)..(256L * 1024 * 1024)
    }
}
