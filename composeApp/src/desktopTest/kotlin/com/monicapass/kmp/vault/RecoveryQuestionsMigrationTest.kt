package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class RecoveryQuestionsMigrationTest {
    private val questions = VaultRecoveryQuestions(1, 10_000, secondCustomText = "Example question?")
    @Test fun questionsResetSameVaultWithTrimmedCaseInsensitiveAnswers() = runTest {
        val storage = MemoryVaultStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("old")
        vault.upsert(VaultEntry("a", "Account", "user", "original-secret"))
        vault.putAttachmentContent("blob", byteArrayOf(2, 9))
        vault.setRecoveryQuestions(questions, " First ", "SECOND")
        val encoded = storage.read()!!
        assertEquals(questions, vault.getRecoveryQuestions())
        assertFalse(encoded.decodeToString().contains("original-secret"))
        vault.lock()
        assertFalse(vault.verifyRecoveryAnswers("wrong", "second"))
        assertFalse(vault.recoverMasterPassword("wrong", "second", "new"))
        assertContentEquals(encoded, storage.read())
        assertTrue(vault.verifyRecoveryAnswers("first", " second "))
        assertTrue(vault.recoverMasterPassword("first", "second", "new"))
        assertFalse(vault.isUnlocked)
        assertIs<VaultOpenResult.InvalidCredentials>(vault.unlock("old"))
        assertIs<VaultOpenResult.Success>(vault.unlock("new"))
        assertEquals("original-secret", vault.getAll().single().password)
        assertContentEquals(byteArrayOf(2, 9), vault.readAttachmentContent("blob"))
    }

    @Test fun questionEnvelopeSurvivesPasswordChangeAndBackup() = runTest {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("old")
        vault.setRecoveryQuestions(questions, "first", "second")
        vault.changeMasterPassword("old", "new")
        val bytes = vault.exportEncryptedBackup()
        val other = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        other.restoreEncryptedBackup(bytes, "new")
        assertEquals(questions, other.getRecoveryQuestions())
        other.lock()
        assertTrue(other.recoverMasterPassword("first", "second", "third"))
        assertIs<VaultOpenResult.Success>(other.unlock("third"))
    }

    @Test fun ambiguousAnswerConcatenationsAndDuplicateQuestionsAreRejected() = runTest {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("old")
        assertFailsWith<IllegalArgumentException> { vault.setRecoveryQuestions(VaultRecoveryQuestions(1, 1), "a", "b") }
        vault.setRecoveryQuestions(questions, "ab", "c")
        vault.lock()
        assertFalse(vault.verifyRecoveryAnswers("a", "bc"))
    }
}
