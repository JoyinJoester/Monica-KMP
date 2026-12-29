package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultRecoveryQuestions

internal interface VaultRecoveryQuestionReader {
    suspend fun readRecoveryQuestions(): VaultRecoveryQuestions?
}

interface VaultStorage {
    suspend fun exists(): Boolean

    suspend fun read(): ByteArray?

    suspend fun write(data: ByteArray)

    /** File-backed stores can reject stale writers atomically across independent sessions. */
    suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) = write(data)
}
