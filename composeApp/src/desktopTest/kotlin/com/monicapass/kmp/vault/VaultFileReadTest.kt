package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultRecoveryQuestions
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class VaultFileReadTest {
    private val wrapped = EncryptedPayload(ByteArray(12), ByteArray(48))
    private val snapshot = EncryptedPayload(ByteArray(12), ByteArray(131_075))
    private val vault = VaultFile(10_000, ByteArray(16), wrapped, snapshot)
    private val questions = VaultRecoveryQuestions(1, 10_000, secondCustomText = "Example question?")
    private val recovery = VaultQuestionEnvelope(questions, 10_000, ByteArray(16), wrapped)

    @Test fun readsOnlyMetadataForBothVersionsAndRejectsInvalidLengthsAndTrailingBytes() {
        for (envelope in listOf(null, recovery)) {
            val data = VaultFileCodec.encode(vault.copy(questionRecovery = envelope))
            var bytesRead = 0
            val result = VaultFileCodec.recoveryQuestions(data.size) { offset, size ->
                bytesRead += size
                data.copyOfRange(offset, offset + size)
            }
            assertEquals(envelope?.questions, result)
            assertEquals(data.size - snapshot.ciphertext.size, bytesRead)
            val malformed = listOf(
                data.copyOf(data.size - 1),
                data + 0.toByte(),
                VaultFileCodec.encode(vault.copy(salt = ByteArray(15), questionRecovery = envelope)),
                data.copyOf().also { it[0] = 0 },
            )
            for (bytes in malformed) {
                assertFailsWith<VaultFormatException> { VaultFileCodec.recoveryQuestions(bytes) }
                assertFailsWith<VaultFormatException> { VaultFileCodec.decode(bytes) }
            }
        }
    }

    @Test fun fileReaderFollowsReplacementAndStaleWritesCompareTheEntireLastBlock() = runTest {
        val directory = Files.createTempDirectory("vault-file-read").toFile()
        val storage = JvmFileVaultStorage(directory.resolve("vault.mkv"))
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        try {
            val original = VaultFileCodec.encode(vault)
            val updated = VaultFileCodec.encode(vault.copy(questionRecovery = recovery))
            storage.write(original)
            assertNull(service.getRecoveryQuestions())
            storage.writeIfUnchanged(updated, original)
            assertEquals(questions, service.getRecoveryQuestions())
            for (index in listOf(0, 65_535, 65_536, updated.lastIndex)) {
                val stale = updated.copyOf().also { it[index]++ }
                assertFailsWith<IllegalStateException> { storage.writeIfUnchanged(original, stale) }
                assertContentEquals(updated, storage.read())
            }
            storage.write(updated.copyOf(updated.size - 1))
            assertFailsWith<VaultFormatException> { service.getRecoveryQuestions() }
        } finally {
            service.close()
            directory.deleteRecursively()
        }
    }
}
