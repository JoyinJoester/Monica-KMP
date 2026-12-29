package com.monicapass.kmp.extensions

import com.monicapass.kmp.platform.DesktopOperatingSystem
import com.monicapass.kmp.platform.desktopOperatingSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val TEXT_LIMIT = 4096

internal class ScriptRunner(private val resources: File?) {
    private fun executable(runtime: String): File {
        val root = requireNotNull(resources)
        require(root.isAbsolute && runtime in setOf("luau", "lua54"))
        val suffix = if (desktopOperatingSystem() == DesktopOperatingSystem.WINDOWS) ".exe" else ""
        val binary = root.resolve("plugins/monica-plugin-$runtime$suffix")
        check(binary.isFile && binary.canExecute() && !Files.isSymbolicLink(binary.toPath()))
        check(binary.canonicalFile.parentFile == root.canonicalFile.resolve("plugins"))
        return binary
    }

    suspend fun run(extension: LocalExtension, input: String): String = withContext(Dispatchers.IO) {
        extension.validate()
        check(extension.enabled)
        val source = requireNotNull(extension.source).encodeToByteArray()
        val text = input.encodeToByteArray()
        require(text.size <= TEXT_LIMIT)
        val binary = executable(extension.manifest.runtime)
        // The parent also enforces a wall clock deadline, including compilation and blocking pipe IO.
        withTimeoutOrNull(1500) {
            suspendCancellableCoroutine<String> { continuation ->
                val builder = ProcessBuilder(binary.absolutePath).directory(binary.parentFile)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                builder.environment().clear()
                val child = builder.start()
                continuation.invokeOnCancellation { child.destroyForcibly() }
                try {
                    DataOutputStream(child.outputStream).use {
                        it.writeInt(source.size)
                        it.write(source)
                        it.write(text)
                    }
                    val result = child.inputStream.use { it.readNBytes(TEXT_LIMIT + 1) }
                    check(result.size <= TEXT_LIMIT && child.waitFor() == 0)
                    continuation.resume(result.decodeToString(throwOnInvalidSequence = true))
                } catch (failure: Exception) {
                    continuation.resumeWithException(failure)
                } finally {
                    if (child.isAlive) child.destroyForcibly()
                }
            }
        } ?: error("Extension deadline exceeded")
    }
}
