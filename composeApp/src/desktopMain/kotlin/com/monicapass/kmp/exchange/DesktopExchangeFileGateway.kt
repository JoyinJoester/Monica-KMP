package com.monicapass.kmp.exchange

import java.io.File
import java.awt.Component
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import java.nio.file.FileAlreadyExistsException
import com.monicapass.kmp.platform.DesktopWorkspacePreferences
import com.monicapass.kmp.platform.PickerMode
import com.monicapass.kmp.platform.WindowsFileDialog
import com.monicapass.kmp.platform.WindowsPickerSession
import com.sun.jna.Platform
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DesktopExchangeFileGateway(
    private val owner: Component,
    private val workspacePreferences: DesktopWorkspacePreferences? = null,
    private val chooserFactory: (() -> JFileChooser)? = null,
) : ExchangeFileGateway, StreamingExportGateway {
    override suspend fun saveStream(name: String, guard: () -> Unit,
        produce: suspend ((ByteArray, Int) -> Unit) -> Unit): String? {
        val selected = chooseFile(true, name, emptyList(), getString(Res.string.kmp_export_file_exists)) ?: return null
        val destination = desktopExportTarget(selected, name)
        writer.writeVerified(destination.toPath(), guard) { open ->
            open().use { output ->
                produce { bytes, count ->
                    guard()
                    output.write(bytes, 0, count)
                }
            }
            true
        }
        return destination.absolutePath
    }

    private val writer = DesktopExportFileWriter()
    override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = openFile(types, null)

    override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
        require(maxBytes > 0) { "Maximum file size must be positive" }
        return openFile(types, maxBytes)
    }

    private suspend fun openFile(types: List<ExchangeFileType>, maxBytes: Int?): ExchangeFile? {
        val file = chooseFile(save = false, suggestedName = null, types = types) ?: return null
        return withContext(Dispatchers.IO) {
            try {
                val limit = ExchangeReadLimits.forSelection(types, file.name, maxBytes)
                ExchangeFile(file.name, file.readExchangeBytes(limit), modifiedMillis = file.lastModified().takeIf { it > 0 })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                throw IOException(localizedExchangeReadError(failure), failure)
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
        val selected = chooseFile(save = true, suggestedName = request.suggestedName, types = types,
            existsMessage = getString(Res.string.kmp_export_file_exists)) ?: return null
        val file = desktopExportTarget(selected, request.suggestedName)
        try {
            writer.write(file.toPath(), request.bytes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val message = getString(if (failure is FileAlreadyExistsException) Res.string.kmp_export_file_exists else Res.string.kmp_export_save_failed)
            throw IOException(message, failure)
        }
        return file.absolutePath
    }

    internal suspend fun chooseFile(
        save: Boolean,
        suggestedName: String?,
        types: List<ExchangeFileType>,
        existsMessage: String? = null,
    ): File? = choose(if (save) PickerMode.SAVE else PickerMode.OPEN, suggestedName, types, existsMessage)

    internal suspend fun chooseFolder(): File? = choose(PickerMode.FOLDER, null, emptyList(), null)

    private suspend fun choose(
        mode: PickerMode,
        suggestedName: String?,
        types: List<ExchangeFileType>,
        existsMessage: String?,
    ): File? {
        val save = mode == PickerMode.SAVE
        val preferences = workspacePreferences.takeUnless { mode == PickerMode.FOLDER }
        val directory = withContext(Dispatchers.IO) { preferences?.directory(save) }
        if (chooserFactory == null && Platform.isWindows()) {
            val conflict = if (save) existsMessage ?: getString(Res.string.kmp_export_file_exists) else null
            val request = WindowsFileDialog(mode, directory, suggestedName, types, conflict)
            val result = WindowsPickerSession.pick(owner, request) { preferences?.rememberDirectory(save, it) }
            if (result != null) return result.file
        }
        return chooseSwing(mode, directory, suggestedName, types, existsMessage)
    }

    private suspend fun chooseSwing(
        mode: PickerMode,
        directory: File?,
        suggestedName: String?,
        types: List<ExchangeFileType>,
        existsMessage: String?,
    ): File? = suspendCancellableCoroutine { continuation ->
        val save = mode == PickerMode.SAVE
        val activeChooser = AtomicReference<JFileChooser?>(null)
        continuation.invokeOnCancellation {
            SwingUtilities.invokeLater { activeChooser.get()?.cancelSelection() }
        }
        SwingUtilities.invokeLater {
            if (!continuation.isActive) return@invokeLater
            try {
                val chooser = (chooserFactory?.invoke() ?: DesktopExportFileChooser()).apply {
                    if (mode == PickerMode.FOLDER) fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                    directory?.let { currentDirectory = it }
                    if (save && this is DesktopExportFileChooser && suggestedName != null && existsMessage != null) {
                        configureExport(suggestedName, existsMessage)
                    }
                    isAcceptAllFileFilterUsed = true
                    // A project's literal .env is a hidden file on Unix desktops.
                    if (!save && types.any { "env" in it.extensions }) isFileHidingEnabled = false
                    suggestedName?.let { name -> selectedFile = File(currentDirectory, File(name).name) }
                    types.forEach { type ->
                        addChoosableFileFilter(FileNameExtensionFilter(type.label, *type.extensions.toTypedArray()))
                    }
                }
                activeChooser.set(chooser)
                if (!continuation.isActive) return@invokeLater
                val result = if (save) chooser.showSaveDialog(owner) else chooser.showOpenDialog(owner)
                // Remember the directory even after a user cancels; no file content is read or written.
                if (mode != PickerMode.FOLDER) chooser.currentDirectory?.let { workspacePreferences?.rememberDirectory(save, it) }
                if (continuation.isActive) {
                    continuation.resume(chooser.selectedFile.takeIf { result == JFileChooser.APPROVE_OPTION })
                }
            } catch (failure: Exception) {
                if (continuation.isActive) continuation.resumeWithException(failure)
            } finally {
                activeChooser.set(null)
            }
        }
    }
}
