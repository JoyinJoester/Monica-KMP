package com.monicapass.kmp.platform

import com.monicapass.kmp.exchange.ExchangeFileType
import kotlin.test.Test
import kotlin.test.assertEquals

class WindowsFileDialogTest {
    @Test fun namedFiltersGroupRelatedExtensionsAndKeepAllFilesLast() {
        val filters = windowsFileFilters(listOf(
            ExchangeFileType("MDBX", listOf("mdbx", "zip")),
            ExchangeFileType("KeePass", listOf("kdbx")),
        ), "All files")
        assertEquals(listOf(
            "MDBX (*.mdbx;*.zip)" to "*.mdbx;*.zip",
            "KeePass (*.kdbx)" to "*.kdbx",
            "All files" to "*.*",
        ), filters)
    }

    @Test fun unrestrictedAttachmentsUseOneLocalizedWildcard() {
        val types = listOf(ExchangeFileType("Attachment", listOf("*")))
        assertEquals(listOf("所有文件" to "*.*"), windowsFileFilters(types, "所有文件"))
    }
}
