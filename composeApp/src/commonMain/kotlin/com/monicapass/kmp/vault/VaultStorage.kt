package com.monicapass.kmp.vault

interface VaultStorage {
    suspend fun exists(): Boolean

    suspend fun read(): ByteArray?

    suspend fun write(data: ByteArray)
}
