package com.monicapass.kmp.exchange

data class KdbxCredentials(
    val password: String? = null,
    val keyFileBytes: ByteArray? = null,
) {
    init {
        require(password != null || keyFileBytes != null) { "KDBX credentials are required" }
        require(keyFileBytes == null || keyFileBytes.isNotEmpty()) { "KDBX key file is empty" }
    }
}

expect fun decodeKeePassKdbx(
    encoded: ByteArray,
    credentials: KdbxCredentials,
    databaseId: Long,
    importedAtEpochMillis: Long,
): PortableVaultData

expect fun encodeKeePassKdbx(
    data: PortableVaultData,
    credentials: KdbxCredentials,
    databaseName: String = "Monica",
): ByteArray
