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

    fun availableRuntimes(): Set<String> = setOf("lua54", "luau").filterTo(mutableSetOf()) { runtime ->
        try {
            executable(runtime)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun run(
        extension: LocalExtension,
        input: String = "",
        values: Map<String, String> = emptyMap(),
        preview: EntryPreview? = null,
    ): String = withContext(Dispatchers.IO) {
        extension.validate()
        check(extension.canRun && extension.manifest.requestsEntry == (preview != null))
        val source = requireNotNull(extension.source).encodeToByteArray()
        val fields = extension.manifest.form
        val typed = fields.isNotEmpty() || preview != null
        require(!typed || input.isEmpty())
        require(values.size == fields.size)
        val payload = if (!typed) {
            input.encodeToByteArray(throwOnInvalidSequence = true).also { require(it.size <= TEXT_LIMIT) }
        } else encodeForm(fields, values, preview)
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
                        // The high bit distinguishes typed form data from the original UTF-8 payload.
                        it.writeInt(if (typed) source.size or Int.MIN_VALUE else source.size)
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

internal fun List<ToolField>.inputBytes(values: Map<String, String>, preview: EntryPreview? = null): Int {
    val extra = if (preview == null) 0 else preview.title.encodeToByteArray().size + preview.host.length
    return extra + sumOf { field ->
        if (field.type == "boolean" || field.type == "counter") 1 else values.getValue(field.id).encodeToByteArray().size
    }
}

private fun encodeForm(fields: List<ToolField>, values: Map<String, String>, preview: EntryPreview?): ByteArray {
    require(fields.inputBytes(values, preview) <= TEXT_LIMIT)
    val buffer = ByteArrayOutputStream()
    DataOutputStream(buffer).use { out ->
        out.writeByte(fields.size + if (preview == null) 0 else 2)
        for (field in fields) {
            val value = values.getValue(field.id)
            require(field.accepts(value))
            out.writeKey(field.id)
            when (field.type) {
                "boolean" -> out.writeByte(if (value.toBooleanStrict()) 2 else 1)
                "counter" -> {
                    out.writeByte(3)
                    out.writeByte(value.toInt())
                }
                else -> out.writeText(value)
            }
        }
        if (preview != null) {
            out.writeKey("entry.title")
            out.writeText(preview.title)
            out.writeKey("entry.host")
            out.writeText(preview.host)
        }
    }
    return buffer.toByteArray()
}

private fun DataOutputStream.writeKey(id: String) {
    writeByte(id.length)
    writeBytes(id) // Validated ASCII identifier.
}

private fun DataOutputStream.writeText(value: String) {
    val bytes = value.encodeToByteArray(throwOnInvalidSequence = true)
    writeByte(0)
    writeShort(bytes.size)
    write(bytes)
}
