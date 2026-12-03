package com.monicapass.kmp.ui.components

import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal actual fun selectionClipText(entry: ClipEntry): String? {
    val data = entry.nativeClipEntry as? Transferable ?: return null
    if (!data.isDataFlavorSupported(DataFlavor.stringFlavor)) return null
    return data.getTransferData(DataFlavor.stringFlavor) as? String
}
