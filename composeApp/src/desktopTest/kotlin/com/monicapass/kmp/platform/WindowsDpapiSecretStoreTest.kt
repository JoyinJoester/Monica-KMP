package com.monicapass.kmp.platform

import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout

class WindowsDpapiSecretStoreTest {
    @Test fun oversizedReplacementCannotOverwriteAnExistingDpapiSecret() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-limit-put-").toFile()
        val secret = "Synthetic-Existing-Hello-Password!".encodeToByteArray()
        val oversized = ByteArray(1_048_577) { 7 }
        try {
            val store = WindowsDpapiSecretStore(directory)
            store.put("synthetic-limit", secret)
            val target = directory.listFiles()!!.single()
            val before = target.readBytes()
            assertFailsWith<IllegalArgumentException> { store.put("synthetic-limit", oversized) }
            assertContentEquals(before, target.readBytes())
            store.withSecret("synthetic-limit") { assertContentEquals(secret, it) }
        } finally { secret.fill(0); oversized.fill(0); directory.deleteRecursively() }
    }

    @Test fun oversizedProtectedFileIsRejectedAndPreservedWithoutDecryption() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-limit-get-").toFile()
        val secret = "Synthetic-Limit-Hello-Password!".encodeToByteArray()
        try {
            val store = WindowsDpapiSecretStore(directory)
            store.put("synthetic-limit", secret)
            val target = directory.listFiles()!!.single()
            java.io.RandomAccessFile(target, "rw").use { it.setLength(1_048_576L + 65_536L + 1L) }
            val before = target.readBytes()
            assertFailsWith<IllegalArgumentException> { store.withSecret("synthetic-limit") { error("Must not deliver an oversized secret") } }
            assertContentEquals(before, target.readBytes())
            assertTrue(store.contains("synthetic-limit"))
        } finally { secret.fill(0); directory.deleteRecursively() }
    }

    @Test fun nativeDpapiConsumerFailureStillWipesItsOwnedPlaintext() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-consume-").toFile()
        val secret = "Synthetic-Hello-Buffer!".encodeToByteArray()
        var owned: ByteArray? = null
        try {
            val store = WindowsDpapiSecretStore(directory)
            store.put("synthetic-consumer", secret)
            assertFailsWith<CancellationException> {
                store.withSecret("synthetic-consumer") { bytes ->
                    assertContentEquals(secret, bytes)
                    owned = bytes
                    throw CancellationException("Synthetic consumer cancelled")
                }
            }
            assertTrue(owned != null && owned!!.all { it == 0.toByte() })
            store.delete("synthetic-consumer")
        } finally { secret.fill(0); directory.deleteRecursively() }
    }

    @Test fun nativeDpapiCancellationWhileConsumerSuspendsWipesBeforeCompletion() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-cancel-").toFile()
        val secret = "Synthetic-Hello-Cancellation!".encodeToByteArray()
        val acquired = CompletableDeferred<ByteArray>()
        val wait = CompletableDeferred<Unit>()
        try {
            val store = WindowsDpapiSecretStore(directory)
            store.put("synthetic-cancel", secret)
            val job = async {
                store.withSecret("synthetic-cancel") { bytes ->
                    val owned = checkNotNull(bytes)
                    acquired.complete(owned)
                    wait.await()
                }
            }
            try {
                val owned = withTimeout(3_000) { acquired.await() }
                assertContentEquals(secret, owned)
                withTimeout(3_000) { job.cancelAndJoin() }
                assertTrue(owned.all { it == 0.toByte() })
            } finally { wait.complete(Unit); job.cancelAndJoin() }
            store.delete("synthetic-cancel")
        } finally { secret.fill(0); directory.deleteRecursively() }
    }

    @Test
    fun isolatedDataDirectoryAlsoOwnsDefaultDpapiSecrets() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-isolated-").toFile()
        val previous = System.getProperty("monica.kmp.dataDir")
        try {
            System.setProperty("monica.kmp.dataDir", directory.absolutePath)
            val store = WindowsDpapiSecretStore()
            val secret = byteArrayOf(1, 2, 3)
            store.put("synthetic-isolation", secret)
            assertTrue(directory.resolve("secrets").listFiles().orEmpty().size == 1)
            assertContentEquals(secret, store.get("synthetic-isolation"))
            store.delete("synthetic-isolation")
            assertTrue(directory.resolve("secrets").listFiles().orEmpty().isEmpty())
        } finally {
            if (previous == null) System.clearProperty("monica.kmp.dataDir") else System.setProperty("monica.kmp.dataDir", previous)
            directory.deleteRecursively()
        }
    }
    @Test
    fun dpapiRoundTripAndDelete() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val directory = Files.createTempDirectory("monica-dpapi-test").toFile()
        try {
            val store = WindowsDpapiSecretStore(directory)
            val secret = "master-password".encodeToByteArray()

            assertFalse(store.contains("vault"))
            store.put("vault", secret)
            assertTrue(store.contains("vault"))
            assertContentEquals(secret, store.get("vault"))
            store.delete("vault")
            assertNull(store.get("vault"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
