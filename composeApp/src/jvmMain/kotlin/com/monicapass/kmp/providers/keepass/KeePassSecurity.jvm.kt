package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.cryptography.format.BaseCiphers
import app.keemobile.kotpass.cryptography.format.TwofishCipher
import app.keemobile.kotpass.database.Credentials
import app.keemobile.kotpass.database.KeePassDatabase
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.database.modifiers.modifyContent
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import okio.ByteString.Companion.toByteString

private val KeePassCipher.id get() = when (this) {
    KeePassCipher.AES -> BaseCiphers.Aes.uuid
    KeePassCipher.CHACHA -> BaseCiphers.ChaCha20.uuid
    KeePassCipher.TWOFISH -> TwofishCipher.uuid
}

internal fun KeePassDatabase.security(): KeePassSecurity {
    val params = (this as? KeePassDatabase.Ver4x)?.header?.kdfParameters
    val argon = params as? KdfParameters.Argon2
    return KeePassSecurity(
        version = if (this is KeePassDatabase.Ver3x) 3 else 4,
        cipher = KeePassCipher.entries.single { it.id == header.cipherId },
        kdf = when (argon?.variant) {
            null -> KeePassKdf.AES
            KdfParameters.Argon2.Variant.Argon2d -> KeePassKdf.ARGON_D
            KdfParameters.Argon2.Variant.Argon2id -> KeePassKdf.ARGON_ID
        },
        rounds = (argon?.iterations ?: (params as? KdfParameters.Aes)?.rounds
            ?: (this as KeePassDatabase.Ver3x).header.transformRounds).toInt(),
        memoryBytes = argon?.memory?.toLong() ?: 0L,
        parallelism = argon?.parallelism?.toInt() ?: 0,
        hasPassword = credentials.passphrase != null,
        hasKeyFile = credentials.key != null,
    )
}

private fun matches(a: EncryptedValue?, b: EncryptedValue?): Boolean {
    if (a == null || b == null) return a === b
    val left = a.getBinary()
    val right = b.getBinary()
    return try { MessageDigest.isEqual(left, right) } finally { left.fill(0); right.fill(0) }
}

internal fun KeePassDatabase.withSecurity(current: Credentials, replacement: Credentials?, settings: KeePassSecurity, time: Instant): KeePassDatabase {
    if (!matches(credentials.passphrase, current.passphrase) || !matches(credentials.key, current.key)) {
        failure(KeePassFailureCode.INVALID_CREDENTIALS)
    }
    if (!settings.valid || settings.version != security().version) failure(KeePassFailureCode.INVALID_OPERATION)
    val updated = replacement ?: credentials
    val result = when (this) {
        is KeePassDatabase.Ver3x -> copy(credentials = updated, header = header.copy(
            cipherId = settings.cipher.id, transformRounds = settings.rounds.toULong()))
        is KeePassDatabase.Ver4x -> copy(credentials = updated, header = header.copy(
            cipherId = settings.cipher.id, kdfParameters = settings.parameters(header.kdfParameters)))
    }
    return result.modifyContent {
        copy(meta = meta.copy(
            settingsChanged = if (settings.version == 4) time else meta.settingsChanged,
            masterKeyChanged = if (replacement == null) meta.masterKeyChanged else time,
        ))
    }
}

private fun KeePassSecurity.parameters(old: KdfParameters): KdfParameters {
    val argon = old as? KdfParameters.Argon2
    if (kdf == KeePassKdf.AES && (argon?.secretKey != null || argon?.associatedData != null)) {
        failure(KeePassFailureCode.READ_ONLY)
    }
    fun salt() = ByteArray(32).also { SecureRandom().nextBytes(it) }.toByteString()
    if (kdf == KeePassKdf.AES) return KdfParameters.Aes(rounds.toULong(), salt())
    val variant = if (kdf == KeePassKdf.ARGON_ID) KdfParameters.Argon2.Variant.Argon2id else KdfParameters.Argon2.Variant.Argon2d
    return KdfParameters.Argon2(variant, salt(), parallelism.toUInt(), memoryBytes.toULong(), rounds.toULong(),
        argon?.version ?: 0x13u, argon?.secretKey, argon?.associatedData)
}
