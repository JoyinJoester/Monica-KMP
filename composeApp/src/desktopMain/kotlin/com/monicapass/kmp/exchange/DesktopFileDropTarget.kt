package com.monicapass.kmp.exchange

import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants.ACTION_COPY
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.READ
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Validate and read a selected dropped file before handing it to an explicit import preview. */
suspend fun readDesktopDroppedFile(file: File, types: List<ExchangeFileType>, maxBytes: Int? = null): ExchangeFile {
    var completedBytes: ByteArray? = null
    try {
        return withContext(Dispatchers.IO) {
            val path = file.toPath()
            if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw IOException("Only regular files can be imported")
            val limit = ExchangeReadLimits.forSelection(types, file.name, maxBytes)
            FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
                if (channel.size() > limit.toLong()) throw ExchangeFileTooLargeException(limit)
                val bytes = Channels.newInputStream(channel).readExchangeBytes(limit)
                completedBytes = bytes
                ExchangeFile(file.name, bytes)
            }
        }
    } catch (cancelled: CancellationException) {
        // IO may finish immediately before the caller's context is cancelled.
        // withContext then rejects delivery; clear that otherwise unowned result.
        completedBytes?.fill(0)
        throw cancelled
    } catch (failure: Exception) {
        completedBytes?.fill(0)
        throw IOException(localizedExchangeReadError(failure), failure)
    }
}

internal fun desktopDroppedFiles(value: Any?): List<File> {
    val list = value as? List<*> ?: throw IOException("Invalid file drop")
    if (list.size != 1 || list.any { it !is File || !it.isAbsolute }) throw IOException("Invalid file drop")
    return list.filterIsInstance<File>()
}

/** Receives paths only. The application must prompt and use the bounded reader before importing. */
class DesktopFileDropTarget(
    private val component: Component,
    private val canAccept: () -> Boolean,
    private val onFiles: (List<File>) -> Boolean,
    private val onFailure: (Exception) -> Unit = {},
) : AutoCloseable {
    private val previous = component.dropTarget
    private var target: DropTarget? = null
    fun attach() {
        check(target == null)
        target = DropTarget(component, ACTION_COPY, object : DropTargetAdapter() {
            override fun dragEnter(event: DropTargetDragEvent) = acceptDrag(event)
            override fun dragOver(event: DropTargetDragEvent) = acceptDrag(event)
            override fun dropActionChanged(event: DropTargetDragEvent) = acceptDrag(event)
            private fun acceptDrag(event: DropTargetDragEvent) {
                if (canAccept() && event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) event.acceptDrag(ACTION_COPY)
                else event.rejectDrag()
            }
            override fun drop(event: DropTargetDropEvent) {
                if (!canAccept() || !event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) { event.rejectDrop(); return }
                event.acceptDrop(ACTION_COPY)
                try {
                    val files = desktopDroppedFiles(event.transferable.getTransferData(DataFlavor.javaFileListFlavor))
                    if (!canAccept()) { event.dropComplete(false); return }
                    event.dropComplete(onFiles(files))
                } catch (failure: Exception) {
                    event.dropComplete(false)
                    onFailure(failure)
                }
            }
        }, true)
    }
    override fun close() {
        val owned = target ?: return
        owned.isActive = false
        if (component.dropTarget === owned) component.dropTarget = previous
        target = null
    }
}
