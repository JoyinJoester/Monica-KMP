package com.monicapass.kmp.exchange

import com.monicapass.kmp.platform.DesktopWorkspacePreferences
import java.awt.Component
import java.io.IOException
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.*

class DesktopFileWorkflowTest {
    @Test fun droppedUnicodeFileUsesTheExistingBoundedReaderAndKeepsItsBytes() = withDirectory { root ->
        val path = root.resolve("合成 导入.csv")
        val original = byteArrayOf(1, 2, 3, 4)
        Files.write(path, original)
        val selected = readDesktopDroppedFile(path.toFile(), listOf(ExchangeFileType("CSV", listOf("csv"))), 4)
        assertEquals(path.fileName.toString(), selected.displayName)
        assertContentEquals(original, selected.bytes)
        assertContentEquals(original, Files.readAllBytes(path))
    }

    @Test fun oversizedDropFailsBeforeImportAndTheSourceIsRetained() = withDirectory { root ->
        val path = root.resolve("oversized.json")
        val original = ByteArray(9) { it.toByte() }
        Files.write(path, original)
        val failure = assertFailsWith<IOException> {
            readDesktopDroppedFile(path.toFile(), listOf(ExchangeFileType("JSON", listOf("json"))), 8)
        }
        assertIs<ExchangeFileTooLargeException>(failure.cause)
        assertContentEquals(original, Files.readAllBytes(path))
    }

    @Test fun directoryAndCancelledDropCannotProduceAnImportFile() = withDirectory { root ->
        assertFailsWith<IOException> { readDesktopDroppedFile(root.toFile(), emptyList()) }
        val cancelled = Job().apply { cancel() }
        assertFailsWith<CancellationException> {
            withContext(cancelled) { readDesktopDroppedFile(root.resolve("not-read.json").toFile(), emptyList()) }
        }
        assertTrue(root.toFile().listFiles().orEmpty().isEmpty())
    }

    @Test fun dropPayloadRejectsEmptyMixedAndUnboundedCollections() {
        val file = Path.of("synthetic.json").toAbsolutePath().toFile()
        assertEquals(listOf(file), desktopDroppedFiles(listOf(file)))
        assertFailsWith<IOException> { desktopDroppedFiles(emptyList<File>()) }
        assertFailsWith<IOException> { desktopDroppedFiles(listOf(file, file)) }
        assertFailsWith<IOException> { desktopDroppedFiles(listOf(file, "not a file")) }
        assertFailsWith<IOException> { desktopDroppedFiles(List(17) { file }) }
        assertFailsWith<IOException> { desktopDroppedFiles(listOf(Path.of("relative.json").toFile())) }
    }

    @Test fun cancelledPickerRemembersItsDirectoryButDoesNotReadOrWriteAFile() = withDirectory { root ->
        val first = Files.createDirectory(root.resolve("first")).toFile()
        val chosen = Files.createDirectory(root.resolve("取消 后目录")).toFile()
        val preferencesFile = root.resolve("desktop-ui.properties").toFile()
        DesktopWorkspacePreferences(preferencesFile).use { preferences ->
            preferences.rememberDirectory(true, first)
            lateinit var owner: JFrame
            SwingUtilities.invokeAndWait { owner = JFrame("Synthetic file workflow owner") }
            try {
                val gateway = DesktopExchangeFileGateway(owner, preferences) {
                    object : JFileChooser() {
                        override fun showSaveDialog(parent: Component?): Int {
                            assertSame(owner, parent)
                            assertEquals(first, currentDirectory)
                            currentDirectory = chosen
                            selectedFile = chosen.resolve("not-saved.csv")
                            return CANCEL_OPTION
                        }
                    }
                }
                assertNull(gateway.save(ExchangeSaveRequest("not-saved.csv", byteArrayOf(1), "text/csv")))
                assertEquals(chosen, preferences.directory(true))
                assertNull(preferences.directory(false))
                assertFalse(chosen.resolve("not-saved.csv").exists())
                preferences.flush()
            } finally { SwingUtilities.invokeAndWait { owner.dispose() } }
        }
        DesktopWorkspacePreferences(preferencesFile).use { assertEquals(chosen, it.directory(true)) }
    }

    @Test fun approvedOpenRestoresTheOpenDirectoryAndPreservesUnicodeSourceBytes() = withDirectory { root ->
        val folder = Files.createDirectory(root.resolve("导入 文件夹")).toFile()
        val source = folder.resolve("合成 数据.json")
        val bytes = byteArrayOf(5, 6, 7, 8)
        source.writeBytes(bytes)
        DesktopWorkspacePreferences(root.resolve("desktop-ui.properties").toFile()).use { preferences ->
            preferences.rememberDirectory(false, folder)
            lateinit var owner: JFrame
            SwingUtilities.invokeAndWait { owner = JFrame("Synthetic open directory owner") }
            try {
                val gateway = DesktopExchangeFileGateway(owner, preferences) {
                    object : JFileChooser() {
                        override fun showOpenDialog(parent: Component?): Int {
                            assertSame(owner, parent)
                            assertEquals(folder, currentDirectory)
                            selectedFile = source
                            return APPROVE_OPTION
                        }
                    }
                }
                val selected = assertNotNull(gateway.openBounded(listOf(ExchangeFileType("JSON", listOf("json"))), bytes.size))
                assertEquals(source.name, selected.displayName)
                assertContentEquals(bytes, selected.bytes)
                assertContentEquals(bytes, source.readBytes())
                assertEquals(folder, preferences.directory(false))
                assertNull(preferences.directory(true))
            } finally { SwingUtilities.invokeAndWait { owner.dispose() } }
        }
    }

    @Test fun approvedSaveReturnsItsCompleteUnicodePathAndKeepsOpenDirectoryIndependent() = withDirectory { root ->
        val folder = Files.createDirectory(root.resolve("保存 文件夹")).toFile()
        val selected = folder.resolve("合成 导出")
        val bytes = byteArrayOf(8, 7, 6, 5)
        DesktopWorkspacePreferences(root.resolve("desktop-ui.properties").toFile()).use { preferences ->
            preferences.rememberDirectory(true, folder)
            lateinit var owner: JFrame
            SwingUtilities.invokeAndWait { owner = JFrame("Synthetic save directory owner") }
            try {
                val gateway = DesktopExchangeFileGateway(owner, preferences) {
                    object : JFileChooser() {
                        override fun showSaveDialog(parent: Component?): Int {
                            assertSame(owner, parent)
                            assertEquals(folder, currentDirectory)
                            assertEquals(folder.resolve("synthetic.csv"), selectedFile)
                            selectedFile = selected
                            return APPROVE_OPTION
                        }
                    }
                }
                val destination = folder.resolve("合成 导出.csv")
                assertEquals(destination.absolutePath, gateway.save(ExchangeSaveRequest("synthetic.csv", bytes, "text/csv")))
                assertContentEquals(bytes, destination.readBytes())
                assertEquals(folder, preferences.directory(true))
                assertNull(preferences.directory(false))
                assertFalse(folder.listFiles().orEmpty().any { it.name.startsWith(".monica-export-") })
            } finally { SwingUtilities.invokeAndWait { owner.dispose() } }
        }
    }

    private fun withDirectory(block: suspend (Path) -> Unit) = runBlocking {
        val directory = Files.createTempDirectory("monica-desktop-file-workflow-")
        try { block(directory) } finally {
            check(directory.fileName.toString().startsWith("monica-desktop-file-workflow-"))
            directory.toFile().deleteRecursively()
        }
    }
}
