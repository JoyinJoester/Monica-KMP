package com.monicapass.kmp.exchange

/** Android ZIP's outer protocol; unrelated to KMP local wrapping or provider KDFs. */
enum class AndroidBackupFormat { COMPATIBLE_V1, ENHANCED_V2 }

expect object AndroidBackupEncryption {
    fun encrypt(plaintext: ByteArray, password: String, format: AndroidBackupFormat = AndroidBackupFormat.COMPATIBLE_V1): ByteArray
    fun decrypt(envelope: ByteArray, password: String): ByteArray
}

internal fun hasAndroidEncryptedBackupPrefix(bytes: ByteArray): Boolean {
    val prefix = "MONICA_ENC_V".encodeToByteArray()
    return bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it] }
}
