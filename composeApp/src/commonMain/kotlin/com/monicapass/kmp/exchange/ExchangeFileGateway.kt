package com.monicapass.kmp.exchange

data class ExchangeFile(
    val displayName: String,
    val bytes: ByteArray,
    val mimeType: String? = null,
    val modifiedMillis: Long? = null,
)

data class ExchangeFileType(
    val label: String,
    val extensions: List<String>,
    val mimeTypes: List<String> = emptyList(),
) {
    init {
        require(label.isNotBlank()) { "File type label cannot be blank" }
        require(extensions.isNotEmpty()) { "At least one file extension is required" }
    }
}

data class ExchangeSaveRequest(
    val suggestedName: String,
    val bytes: ByteArray,
    val mimeType: String,
) {
    init {
        require(suggestedName.isNotBlank()) { "Suggested file name cannot be blank" }
        require(mimeType.isNotBlank()) { "MIME type cannot be blank" }
    }
}

interface StreamingExportGateway {
    suspend fun saveStream(name: String, guard: () -> Unit,
        produce: suspend ((ByteArray, Int) -> Unit) -> Unit): String?
}

interface ExchangeFileGateway {
    suspend fun open(types: List<ExchangeFileType>): ExchangeFile?
    suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
        require(maxBytes > 0) { "Maximum file size must be positive" }
        return open(types)?.also { require(it.bytes.size <= maxBytes) { "Selected file is too large" } }
    }
    suspend fun save(request: ExchangeSaveRequest): String?
}

object UnavailableExchangeFileGateway : ExchangeFileGateway {
    override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? =
        error("Platform file access is unavailable")

    override suspend fun save(request: ExchangeSaveRequest): String? =
        error("Platform file access is unavailable")
}
