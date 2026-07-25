package com.monicapass.kmp.vault

internal data class VaultBackupBundle(
    val vaultBytes: ByteArray,
    val attachmentBlobs: Map<String, ByteArray>,
)

internal object VaultBackupBundleCodec {
    private val magic = "MONICAB2".encodeToByteArray()
    private const val maxVaultBytes = 64 * 1024 * 1024
    private const val maxBlobBytes = 64 * 1024 * 1024 + 1_024
    private const val maxAttachments = 10_000
    private const val maxBundleBytes = 256 * 1024 * 1024

    fun encode(bundle: VaultBackupBundle): ByteArray {
        require(bundle.vaultBytes.size <= maxVaultBytes)
        require(bundle.attachmentBlobs.size <= maxAttachments)
        val parts = mutableListOf<ByteArray>(magic, field(bundle.vaultBytes), intBytes(bundle.attachmentBlobs.size))
        bundle.attachmentBlobs.forEach { (id, data) ->
            parts += field(id.encodeToByteArray())
            parts += field(data)
        }
        val size = parts.sumOf(ByteArray::size)
        require(size <= maxBundleBytes) { "Backup bundle exceeds the supported size" }
        return ByteArray(size).also { output ->
            var offset = 0
            parts.forEach { part ->
                part.copyInto(output, offset)
                offset += part.size
            }
        }
    }

    fun decode(data: ByteArray): VaultBackupBundle? {
        if (data.size < magic.size || !data.copyOfRange(0, magic.size).contentEquals(magic)) return null
        require(data.size <= maxBundleBytes) { "Backup bundle exceeds the supported size" }
        val reader = Reader(data, magic.size)
        val vaultBytes = reader.field(maxVaultBytes)
        val count = reader.int()
        require(count in 0..maxAttachments) { "Invalid backup attachment count" }
        val blobs = linkedMapOf<String, ByteArray>()
        repeat(count) {
            val id = reader.field(512).decodeToString()
            require(id.isNotBlank() && blobs.put(id, reader.field(maxBlobBytes)) == null) {
                "Invalid backup attachment id"
            }
        }
        require(reader.finished) { "Unexpected backup bundle data" }
        return VaultBackupBundle(vaultBytes, blobs)
    }

    private fun field(value: ByteArray): ByteArray = intBytes(value.size) + value
    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private class Reader(private val data: ByteArray, private var offset: Int) {
        val finished: Boolean get() = offset == data.size

        fun int(): Int {
            val value = raw(4)
            return ((value[0].toInt() and 0xff) shl 24) or
                ((value[1].toInt() and 0xff) shl 16) or
                ((value[2].toInt() and 0xff) shl 8) or
                (value[3].toInt() and 0xff)
        }

        fun field(maxSize: Int): ByteArray {
            val size = int()
            require(size in 0..maxSize && offset <= data.size - size) { "Invalid backup field" }
            return raw(size)
        }

        private fun raw(size: Int): ByteArray {
            require(size >= 0 && offset <= data.size - size) { "Truncated backup bundle" }
            return data.copyOfRange(offset, offset + size).also { offset += size }
        }
    }
}
