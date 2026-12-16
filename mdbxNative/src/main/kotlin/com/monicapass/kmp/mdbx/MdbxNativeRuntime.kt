package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import uniffi.mdbx_ffi.*

/** Load only this distribution's verified native library, never a search-path library. */
object MdbxNativeRuntime {
    internal const val allowGlitter = true
    @Volatile private var loaded = false
    val isAvailable: Boolean get() = MdbxNativePlatform.detect()?.let {
        javaClass.getResource("/monica-native/${it.resourceId}/${it.libraryName}") != null
    } == true

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        val platform = checkNotNull(MdbxNativePlatform.detect()) { "Unsupported MDBX desktop platform" }
        val base = "/monica-native/${platform.resourceId}/"
        val expected = checkNotNull(javaClass.getResourceAsStream(base + "mdbx_ffi.sha256")).bufferedReader().use { it.readText().trim() }
        require(expected.matches(Regex("[a-f0-9]{64}")))
        val bytes = checkNotNull(javaClass.getResourceAsStream(base + platform.libraryName)).use { input ->
            input.readNBytes(64 * 1024 * 1024 + 1).also { check(it.size in 1..64 * 1024 * 1024 && input.read() == -1) }
        }
        check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == expected)
        val directory = Files.createTempDirectory("monica-mdbx-")
        directory.toFile().deleteOnExit()
        val library = directory.resolve(platform.libraryName)
        Files.write(library, bytes, StandardOpenOption.CREATE_NEW)
        library.toFile().deleteOnExit()
        System.setProperty("uniffi.component.mdbx_ffi.libraryOverride", library.toAbsolutePath().toString())
        val manifest = mdbxRuntimeManifest()
        check(manifest.ffiAbiProfile == "mdbx-ffi-abi-v1" && manifest.writableStorageFormat == "MDBX-3" && manifest.currentSchemaVersion == 17u)
        check(mdbxRuntimeCapabilities().containsAll(listOf("kmp-private-operation-proof-v2", "kmp-private-snapshot-operation-v1"))) {
            "Native runtime lacks durable private operation support"
        }
        loaded = true
    }
}
