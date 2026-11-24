package com.monicapass.kmp.platform

import java.nio.file.Files
import java.util.Base64
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class LinuxSecretServiceStoreTest {
    @Test fun secretBytesUseStdinAndReturnedBuffersAreCleared() = runBlocking {
        val secret = "synthetic private sample".encodeToByteArray()
        var stored: ByteArray? = null
        val returned = Base64.getEncoder().encode(secret)
        val runner = SecretToolRunner { args, input ->
            assertFalse(args.joinToString().contains("synthetic private sample"))
            assertFalse(args.joinToString().contains("private-alias"))
            when (args.first()) {
                "store" -> { stored = input; assertContentEquals(secret, Base64.getDecoder().decode(input)); SecretToolResult(0, ByteArray(0)) }
                else -> SecretToolResult(0, returned)
            }
        }
        val store = LinuxSecretServiceStore(java.io.File("synthetic-scope"), runner)
        store.put("private-alias", secret)
        assertTrue(stored!!.all { it == 0.toByte() })
        assertContentEquals(secret, store.get("private-alias"))
        assertTrue(returned.all { it == 0.toByte() })
        assertEquals('s'.code.toByte(), secret[0], "Caller owns the input")
    }
    @Test fun failedWriteDoesNotFallBackToAFileAndLookupFailureReturnsNoSecret() = runBlocking {
        val root = Files.createTempDirectory("monica-secret-failure-").toFile()
        try {
            val store = LinuxSecretServiceStore(root, SecretToolRunner { _, _ -> SecretToolResult(1, ByteArray(0)) })
            assertFailsWith<IllegalStateException> { store.put("sample", byteArrayOf(1)) }
            assertNull(store.get("sample"))
            assertFailsWith<IllegalStateException> { store.delete("sample") }
            assertTrue(root.listFiles()!!.isEmpty())
        } finally { root.delete() }
    }
    @Test fun malformedAndOversizedProviderValuesAreRejected() = runBlocking {
        for (bytes in listOf("invalid!".encodeToByteArray(), Base64.getEncoder().encode(ByteArray(1_048_577)))) {
            val store = LinuxSecretServiceStore(java.io.File("synthetic-scope"), SecretToolRunner { _, _ -> SecretToolResult(0, bytes) })
            assertFails { store.get("sample") }
            assertTrue(bytes.all { it == 0.toByte() })
        }
    }
    @Test fun realLinuxSecretServiceRoundTripUsesOnlyAnIsolatedTestAlias() = runBlocking {
        org.junit.Assume.assumeTrue(System.getProperty("os.name") == "Linux" && System.getenv("MONICA_KMP_TEST_SECRET_SERVICE") == "1")
        val root = Files.createTempDirectory("monica-secret-provider-").toFile()
        val store = LinuxSecretServiceStore(root)
        val secret = byteArrayOf(0, 1, 13, 10, -1, 42)
        try {
            store.put("fixture", secret)
            assertContentEquals(secret, store.get("fixture"))
            store.put("fixture", byteArrayOf(3, 4))
            assertContentEquals(byteArrayOf(3, 4), store.get("fixture"))
            store.delete("fixture")
            assertNull(store.get("fixture"))
        } finally { runCatching { store.delete("fixture") }; root.delete(); secret.fill(0) }
    }
}
