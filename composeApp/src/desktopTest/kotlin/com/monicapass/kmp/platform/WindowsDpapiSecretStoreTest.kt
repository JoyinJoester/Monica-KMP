package com.monicapass.kmp.platform

import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsDpapiSecretStoreTest {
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
