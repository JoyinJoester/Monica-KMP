package com.monicapass.kmp.exchange

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import javax.swing.JFileChooser
import javax.swing.JTextArea

internal fun desktopExportTarget(selected: File, suggestedName: String): File {
    val extension = suggestedName.substringAfterLast('.', missingDelimiterValue = "")
    return if (extension.isNotBlank() && !selected.name.endsWith(".$extension", ignoreCase = true)) {
        File(selected.parentFile, "${selected.name}.$extension")
    } else selected
}

/** Inline feedback stays inside the owned picker and does not create a second modal window. */
internal class DesktopExportFileChooser : JFileChooser() {
    private var exportName: String? = null
    private var existsMessage: String = ""
    internal val exportHint = JTextArea(3, 24).apply {
        isEditable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = true
    }

    fun configureExport(suggestedName: String, message: String) {
        exportName = suggestedName
        existsMessage = message
        accessory = exportHint
    }

    override fun approveSelection() {
        val name = exportName
        val selected = selectedFile
        if (name != null && selected != null && Files.exists(desktopExportTarget(selected, name).toPath(), NOFOLLOW_LINKS)) {
            exportHint.text = existsMessage
            exportHint.accessibleContext.accessibleName = existsMessage
            return
        }
        exportHint.text = ""
        exportHint.accessibleContext.accessibleName = ""
        super.approveSelection()
    }
}
