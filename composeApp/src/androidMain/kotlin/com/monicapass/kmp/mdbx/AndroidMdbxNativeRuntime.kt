package com.monicapass.kmp.mdbx

import android.content.Context
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import uniffi.mdbx_ffi.*

/** Android loads only its installed ABI library, never a desktop extraction. */
object MdbxNativeRuntime {
    internal const val allowGlitter = false
    @Volatile private var context: Context? = null
    @Volatile private var loaded = false
    fun initialize(context: Context) { this.context = context.applicationContext }
    internal val durableStorageRoot get() = File(checkNotNull(context).applicationInfo.dataDir).toPath().toRealPath()
    internal fun privateFilesDirectory(app: Context): Path {
        // Android Owner may expose /data/user/0 as a system symlink to /data/data.
        // Resolve only the framework-owned app boundary; child links stay rejected.
        val declared = File(app.applicationInfo.dataDir).toPath().toAbsolutePath().normalize()
        val supplied = app.filesDir.toPath().toAbsolutePath().normalize()
        require(supplied.parent == declared && supplied.fileName.toString() == "files")
        val directory = declared.toRealPath().resolve("files")
        require(Files.isDirectory(directory, NOFOLLOW_LINKS) && !Files.isSymbolicLink(directory))
        return directory
    }
    val isAvailable: Boolean get() {
        val app = context ?: return false
        return Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" } &&
            File(app.applicationInfo.nativeLibraryDir, "libmdbx_ffi.so").isFile
    }
    @Synchronized fun ensureLoaded() {
        if (loaded) return
        val app = checkNotNull(context)
        check(isAvailable)
        val file = File(app.applicationInfo.nativeLibraryDir, "libmdbx_ffi.so")
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) }
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        val verified = Build.SUPPORTED_ABIS.filter { it == "arm64-v8a" || it == "x86_64" }.any { abi ->
            runCatching { app.assets.open("mdbx-native/$abi.sha256").bufferedReader().use { it.readText().trim() } == actual }.getOrDefault(false)
        }
        check(verified) { "Installed native ABI does not match the packaged manifest" }
        System.setProperty("uniffi.component.mdbx_ffi.libraryOverride", file.absolutePath)
        val manifest = mdbxRuntimeManifest()
        check(manifest.ffiAbiProfile == "mdbx-ffi-abi-v1" && manifest.writableStorageFormat == "MDBX-3" && manifest.currentSchemaVersion == 17u)
        check(mdbxRuntimeCapabilities().containsAll(listOf("kmp-private-operation-proof-v2", "kmp-private-snapshot-operation-v1")))
        loaded = true
    }
}
