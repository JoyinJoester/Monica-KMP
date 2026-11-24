package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VaultWorkerDispatchTest {
    @Test
    fun cryptoAndStorageUseTheWorkerButPlatformPublicationKeepsItsCallerThread() = runTest {
        val operations = ConcurrentLinkedQueue<String>()
        val callerThread = Thread.currentThread().name
        val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "monica-vault-test-worker") }.asCoroutineDispatcher()
        try {
            val storage = object : VaultStorage {
                var bytes: ByteArray? = null
                override suspend fun exists(): Boolean {
                    operations.add(Thread.currentThread().name)
                    return bytes != null
                }
                override suspend fun read(): ByteArray? {
                    operations.add(Thread.currentThread().name)
                    return bytes?.copyOf()
                }
                override suspend fun write(data: ByteArray) {
                    operations.add(Thread.currentThread().name)
                    bytes = data.copyOf()
                }
            }
            val delegate = JvmVaultCrypto(defaultKdfIterations = 10_000)
            val crypto = object : VaultCrypto by delegate {
                override fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
                    operations.add(Thread.currentThread().name)
                    return delegate.deriveKey(password, salt, iterations)
                }
                override fun decrypt(key: ByteArray, payload: EncryptedPayload, authenticatedData: ByteArray): ByteArray {
                    operations.add(Thread.currentThread().name)
                    return delegate.decrypt(key, payload, authenticatedData)
                }
            }
            val service = SecureVaultService(storage, crypto, workerContext = worker)
            service.hasVault()
            service.create("synthetic-password")
            service.saveEntry(VaultEntry("one", "Synthetic", "user", "secret"), 1L)
            service.lock()
            service.unlock("synthetic-password")
            val request = assertNotNull(service.readAutofillSnapshot())
            assertTrue(service.publishIfSessionCurrent(request.generation) {
                assertEquals(callerThread, Thread.currentThread().name)
            })
            assertTrue(operations.isNotEmpty())
            assertTrue(operations.all { it == "monica-vault-test-worker" }, operations.toString())
        } finally {
            worker.close()
        }
    }
}
