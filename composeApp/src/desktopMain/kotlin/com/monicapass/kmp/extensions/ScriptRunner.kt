package com.monicapass.kmp.extensions

import com.monicapass.kmp.platform.DesktopOperatingSystem
import com.monicapass.kmp.platform.desktopOperatingSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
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

    suspend fun run(extension: LocalExtension, input: String = "", values: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) { execute(extension, input, values) }

    private suspend fun execute(extension: LocalExtension, input: String, values: Map<String, String>): String {
        extension.validate()
        check(extension.enabled)
        val source = requireNotNull(extension.source).encodeToByteArray()
        val fields = extension.manifest.form
        require(fields.isEmpty() || input.isEmpty())
        require(values.size == fields.size)
        val payload = if (fields.isEmpty()) {
            input.encodeToByteArray(throwOnInvalidSequence = true).also { require(it.size <= TEXT_LIMIT) }
        } else encodeForm(fields, values)
        val binary = executable(extension.manifest.runtime)
        // The parent also enforces a wall clock deadline, including compilation and blocking pipe IO.
        return withTimeoutOrNull(1500) {
            suspendCancellableCoroutine<String> { continuation ->
                val builder = ProcessBuilder(binary.absolutePath).directory(binary.parentFile)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                builder.environment().clear()
                val child = builder.start()
                continuation.invokeOnCancellation { child.destroyForcibly() }
                try {
                    DataOutputStream(child.outputStream).use {
                        // The high bit distinguishes typed form data from the original UTF-8 payload.
                        it.writeInt(if (fields.isEmpty()) source.size else source.size or Int.MIN_VALUE)
                        it.write(source)
                        it.write(payload)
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

internal fun List<ToolField>.inputBytes(values: Map<String, String>): Int = sumOf { field ->
    if (field.type == "boolean") 1 else values.getValue(field.id).encodeToByteArray().size
}

private fun encodeForm(fields: List<ToolField>, values: Map<String, String>): ByteArray {
    require(fields.inputBytes(values) <= TEXT_LIMIT)
    val buffer = ByteArrayOutputStream()
    DataOutputStream(buffer).use { out ->
        out.writeByte(fields.size)
        for (field in fields) {
            val value = values.getValue(field.id)
            out.writeByte(field.id.length)
            out.writeBytes(field.id) // Validated ASCII identifier.
            if (field.type == "boolean") {
                out.writeByte(if (value.toBooleanStrict()) 2 else 1)
            } else {
                require(!field.required || value.isNotBlank())
                require(field.type != "select" || value in field.options)
                val bytes = value.encodeToByteArray(throwOnInvalidSequence = true)
                out.writeByte(0)
                out.writeShort(bytes.size)
                out.write(bytes)
            }
        }
    }
    return buffer.toByteArray()
}
