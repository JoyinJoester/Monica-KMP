package com.monicapass.kmp.exchange

import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

class DesktopExchangeFileGateway : ExchangeFileGateway {
    override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? {
        val file = chooseFile(save = false, suggestedName = null, types = types) ?: return null
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        return ExchangeFile(file.name, bytes)
    }

    override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
        require(maxBytes > 0) { "Maximum file size must be positive" }
        val file = chooseFile(save = false, suggestedName = null, types = types) ?: return null
        return withContext(Dispatchers.IO) {
            require(file.length() <= maxBytes.toLong()) { "Selected file exceeds the ${maxBytes / (1024 * 1024)} MiB limit" }
            file.inputStream().use { input ->
                val output = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= maxBytes) { "Selected file exceeds the ${maxBytes / (1024 * 1024)} MiB limit" }
                    output.write(buffer, 0, read)
                }
                ExchangeFile(file.name, output.toByteArray())
            }
        }
    }

    override suspend fun save(request: ExchangeSaveRequest): String? {
        val extension = request.suggestedName.substringAfterLast('.', missingDelimiterValue = "")
        val types = if (extension.isBlank()) {
            emptyList()
        } else {
            listOf(ExchangeFileType(extension.uppercase(), listOf(extension), listOf(request.mimeType)))
        }
        val selected = chooseFile(save = true, suggestedName = request.suggestedName, types = types) ?: return null
        val file = if (extension.isNotBlank() && !selected.name.endsWith(".$extension", ignoreCase = true)) {
            File(selected.parentFile, "${selected.name}.$extension")
        } else {
            selected
        }
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val temporary = File(file.parentFile, ".${file.name}.tmp")
            temporary.writeBytes(request.bytes)
            if (file.exists() && !file.delete()) error("Cannot replace ${file.name}")
            if (!temporary.renameTo(file)) {
                temporary.copyTo(file, overwrite = true)
                temporary.delete()
            }
        }
        return file.absolutePath
    }

    private suspend fun chooseFile(
        save: Boolean,
        suggestedName: String?,
        types: List<ExchangeFileType>,
    ): File? = suspendCancellableCoroutine { continuation ->
        SwingUtilities.invokeLater {
            if (!continuation.isActive) return@invokeLater
            val chooser = JFileChooser().apply {
                isAcceptAllFileFilterUsed = true
                suggestedName?.let { selectedFile = File(it) }
                types.forEach { type ->
                    addChoosableFileFilter(FileNameExtensionFilter(type.label, *type.extensions.toTypedArray()))
                }
            }
            val result = if (save) chooser.showSaveDialog(null) else chooser.showOpenDialog(null)
            continuation.resume(chooser.selectedFile.takeIf { result == JFileChooser.APPROVE_OPTION })
        }
    }
}
