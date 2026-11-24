package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import uniffi.mdbx_ffi.*

/** Load only this distribution's verified DLL, never an arbitrary search-path library. */
object MdbxNativeRuntime {
    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        check(System.getProperty("os.name").startsWith("Windows") && System.getProperty("os.arch") in setOf("amd64", "x86_64"))
        val base = "/monica-native/windows-x86_64/"
        val expected = checkNotNull(javaClass.getResourceAsStream(base + "mdbx_ffi.sha256")).bufferedReader().use { it.readText().trim() }
        require(expected.matches(Regex("[a-f0-9]{64}")))
        val bytes = checkNotNull(javaClass.getResourceAsStream(base + "mdbx_ffi.dll")).use { input ->
            input.readNBytes(64 * 1024 * 1024 + 1).also { check(it.size in 1..64 * 1024 * 1024 && input.read() == -1) }
        }
        check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == expected)
        val directory = Files.createTempDirectory("monica-mdbx-")
        directory.toFile().deleteOnExit()
        val library = directory.resolve("mdbx_ffi.dll")
        Files.write(library, bytes, StandardOpenOption.CREATE_NEW)
        library.toFile().deleteOnExit()
        System.setProperty("uniffi.component.mdbx_ffi.libraryOverride", library.toAbsolutePath().toString())
        val manifest = mdbxRuntimeManifest()
        check(manifest.ffiAbiProfile == "mdbx-ffi-abi-v1" && manifest.writableStorageFormat == "MDBX-2" && manifest.currentSchemaVersion == 17u)
        loaded = true
    }
}
