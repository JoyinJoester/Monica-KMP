package com.monicapass.kmp.vault

/** Inject faults around the actual commit, including the file store's stale-writer check. */
internal abstract class InterceptingVaultStorage(private val storage: VaultStorage) : VaultStorage by storage {
    final override suspend fun write(data: ByteArray) = intercept { storage.write(data) }

    final override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) = intercept {
        storage.writeIfUnchanged(data, expected)
    }

    protected abstract suspend fun intercept(commit: suspend () -> Unit)
}
