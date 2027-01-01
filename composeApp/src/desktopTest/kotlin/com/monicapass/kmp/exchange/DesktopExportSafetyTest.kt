package com.monicapass.kmp.exchange

import java.awt.Component
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlin.test.*

/** Only disposable synthetic files enter this directory; the real platform publisher is used. */
class DesktopExportSafetyTest {
    @Test fun newUnicodeTargetReceivesCompleteBytesAndTemporaryFilesAreRemoved() = withDirectory { directory ->
        val bytes = ByteArray(2 * 1024 * 1024 + 71) { (it % 251).toByte() }
        val target = directory.resolve("合成 导出.csv")
        DesktopExportFileWriter().write(target, bytes)
        assertContentEquals(bytes, Files.readAllBytes(target))
        assertEquals(listOf(target.fileName.toString()), fileNames(directory))
    }

    @Test fun emptyExportCreatesAnEmptyNewFile() = withDirectory { directory ->
        val target = directory.resolve("empty.txt")
        DesktopExportFileWriter().write(target, byteArrayOf())
        assertEquals(0L, Files.size(target))
    }

    @Test fun directoryCollisionAndMissingParentDoNotChangeExistingFilesOrCreateDirectories() = withDirectory { directory ->
        val targetDirectory = Files.createDirectory(directory.resolve("existing.csv"))
        val marker = targetDirectory.resolve("retained.txt")
        Files.write(marker, byteArrayOf(4))
        assertFailsWith<FileAlreadyExistsException> { DesktopExportFileWriter().write(targetDirectory, byteArrayOf(9)) }
        assertContentEquals(byteArrayOf(4), Files.readAllBytes(marker))
        val missingParent = directory.resolve("missing")
        assertFailsWith<IOException> { DesktopExportFileWriter().write(missingParent.resolve("new.csv"), byteArrayOf(9)) }
        assertFalse(Files.exists(missingParent))
        assertEquals(listOf("existing.csv"), fileNames(directory))
    }

    @Test fun existingTargetAndUnrelatedOldTemporaryFileKeepTheirBytes() = withDirectory { directory ->
        val target = directory.resolve("synthetic.csv")
        val oldTemporary = directory.resolve(".synthetic.csv.tmp")
        val old = byteArrayOf(1, 2, 3)
        Files.write(target, old); Files.write(oldTemporary, old)
        assertFailsWith<FileAlreadyExistsException> { DesktopExportFileWriter().write(target, byteArrayOf(9)) }
        assertContentEquals(old, Files.readAllBytes(target))
        assertContentEquals(old, Files.readAllBytes(oldTemporary))
        assertEquals(2, fileNames(directory).size)
    }

    @Test fun targetCreatedDuringPreparationCannotBeOverwritten() = withDirectory { directory ->
        val target = directory.resolve("race.csv")
        val competing = byteArrayOf(7, 8)
        val writer = DesktopExportFileWriter(publish = { temporary, destination ->
            Files.write(destination, competing)
            publishNewDesktopExport(temporary, destination)
        })
        assertFailsWith<FileAlreadyExistsException> { writer.write(target, byteArrayOf(9)) }
        assertContentEquals(competing, Files.readAllBytes(target))
        assertEquals(listOf("race.csv"), fileNames(directory))
    }

    @Test fun failedPublicationLeavesNoPartialTargetAndOnlyRemovesItsOwnTemporaryFile() = withDirectory { directory ->
        val target = directory.resolve("failure.csv")
        val marker = directory.resolve("unrelated.tmp")
        Files.write(marker, byteArrayOf(3))
        val writer = DesktopExportFileWriter(publish = { temporary, _ ->
            assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(temporary))
            throw IOException("Synthetic publication failure")
        })
        assertFailsWith<IOException> { writer.write(target, byteArrayOf(1, 2)) }
        assertFalse(Files.exists(target))
        assertEquals(listOf("unrelated.tmp"), fileNames(directory))
        assertContentEquals(byteArrayOf(3), Files.readAllBytes(marker))
    }

    @Test fun cancelBeforePublicationRemovesThePreparedFileWithoutPublishing() = withDirectory { directory ->
        val prepared = CompletableDeferred<Unit>()
        val target = directory.resolve("cancel.csv")
        val writer = DesktopExportFileWriter(beforePublish = { prepared.complete(Unit); awaitCancellation() })
        val writing = launch { writer.write(target, byteArrayOf(1, 2, 3)) }
        prepared.await()
        writing.cancelAndJoin()
        assertFalse(Files.exists(target))
        assertTrue(fileNames(directory).isEmpty())
    }

    @Test fun cancellationAfterPublicationKeepsTheCompleteExport() = withDirectory { directory ->
        val target = directory.resolve("committed.csv")
        lateinit var writing: Job
        val writer = DesktopExportFileWriter(publish = { temporary, destination ->
            publishNewDesktopExport(temporary, destination)
            writing.cancel()
        })
        writing = launch(start = CoroutineStart.LAZY) { writer.write(target, byteArrayOf(1, 2, 3)) }
        writing.start(); writing.join()
        assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(target))
        assertEquals(listOf("committed.csv"), fileNames(directory))
    }

    @Test fun cancellingThePickerDoesNotCreateAnyFile() = withDirectory { directory ->
        withOwner { owner ->
            val gateway = DesktopExchangeFileGateway(owner) { object : JFileChooser() {
                override fun showSaveDialog(parent: Component?): Int { selectedFile = directory.resolve("cancel.csv").toFile(); return CANCEL_OPTION }
            } }
            assertNull(gateway.save(ExchangeSaveRequest("cancel.csv", byteArrayOf(1), "text/csv")))
            assertTrue(fileNames(directory).isEmpty())
        }
    }

    @Test fun streamedExportPublishesOnlyCompleteCurrentData() = withDirectory { directory ->
        withOwner { owner ->
            val target = directory.resolve("sample.bin")
            val gateway = DesktopExchangeFileGateway(owner) { object : JFileChooser() {
                override fun showSaveDialog(parent: Component?): Int {
                    selectedFile = target.toFile()
                    return APPROVE_OPTION
                }
            } }
            var current = true
            assertFailsWith<IllegalStateException> {
                gateway.saveStream("sample.bin", { check(current) }) { write ->
                    write(byteArrayOf(1, 2), 2)
                    current = false
                }
            }
            assertTrue(fileNames(directory).isEmpty())
            assertFailsWith<IOException> {
                gateway.saveStream("sample.bin", {}) { write ->
                    write(byteArrayOf(1, 2), 2)
                    throw IOException("synthetic interrupted transfer")
                }
            }
            assertTrue(fileNames(directory).isEmpty())
            gateway.saveStream("sample.bin", {}) { write ->
                write(byteArrayOf(1, 2), 2)
                write(byteArrayOf(3, 4), 1)
            }
            assertContentEquals(byteArrayOf(1, 2, 3), Files.readAllBytes(target))
        }
    }

    @Test fun gatewayAddsExtensionAndRefusesCollisionEvenIfAPickerApprovesIt() = withDirectory { directory ->
        withOwner { owner ->
            val selected = directory.resolve("synthetic").toFile()
            val gateway = DesktopExchangeFileGateway(owner) { object : JFileChooser() {
                override fun showSaveDialog(parent: Component?): Int { selectedFile = selected; return APPROVE_OPTION }
            } }
            val request = ExchangeSaveRequest("synthetic.csv", byteArrayOf(1, 2), "text/csv")
            val saved = assertNotNull(gateway.save(request))
            assertEquals(directory.resolve("synthetic.csv").toString(), saved)
            assertFailsWith<IOException> { gateway.save(request.copy(bytes = byteArrayOf(9))) }
            assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(directory.resolve("synthetic.csv")))
            assertEquals(listOf("synthetic.csv"), fileNames(directory))
        }
    }

    @Test fun finalExtensionCollisionKeepsPickerOpenWithLocalizedFeedback() = withDirectory { directory ->
        val previous = Locale.getDefault()
        try {
            val localizedPrefixes = mapOf(
                "en" to ("A file" to "Could not save"),
                "zh" to ("同名文件" to "无法保存"),
                "ja" to ("同じ名前" to "ファイルを保存"),
                "ru" to ("Файл с таким" to "Не удалось"),
                "vi" to ("Đã có" to "Không thể lưu"),
            )
            for ((language, prefixes) in localizedPrefixes) {
                Locale.setDefault(Locale.forLanguageTag(language))
                val message = getString(Res.string.kmp_export_file_exists)
                assertTrue(message.startsWith(prefixes.first), "Unexpected locale for $language: $message")
                assertTrue(getString(Res.string.kmp_export_save_failed).startsWith(prefixes.second))
                val target = directory.resolve("synthetic.csv")
                Files.write(target, byteArrayOf(7))
                SwingUtilities.invokeAndWait {
                    val chooser = DesktopExportFileChooser()
                    chooser.configureExport("export.csv", message)
                    var approved = 0
                    chooser.addActionListener { if (it.actionCommand == JFileChooser.APPROVE_SELECTION) approved++ }
                    chooser.selectedFile = directory.resolve("synthetic").toFile()
                    chooser.approveSelection()
                    assertEquals(0, approved)
                    assertEquals(message, chooser.exportHint.text)
                    chooser.selectedFile = directory.resolve("new-$language.csv").toFile()
                    chooser.approveSelection()
                    assertEquals(1, approved)
                    assertEquals("", chooser.exportHint.text)
                    assertEquals("", chooser.exportHint.accessibleContext.accessibleName)
                }
                assertContentEquals(byteArrayOf(7), Files.readAllBytes(target))
            }
        } finally { Locale.setDefault(previous) }
    }

    @Test fun uppercaseExtensionIsNotDuplicated() {
        val selected = Path.of("synthetic.CSV").toFile()
        assertEquals(selected, desktopExportTarget(selected, "export.csv"))
    }

    private fun withDirectory(block: suspend kotlinx.coroutines.CoroutineScope.(Path) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("monica-desktop-export-test-")
        try { block(directory) } finally {
            check(directory.fileName.toString().startsWith("monica-desktop-export-test-"))
            directory.toFile().deleteRecursively()
        }
    }

    private suspend fun withOwner(block: suspend (JFrame) -> Unit) {
        lateinit var owner: JFrame
        SwingUtilities.invokeAndWait { owner = JFrame("Synthetic export owner") }
        try { block(owner) } finally { SwingUtilities.invokeAndWait { owner.dispose() } }
    }
    private fun fileNames(directory: Path) = Files.list(directory).use { it.map { path -> path.fileName.toString() }.sorted().toList() }
}
