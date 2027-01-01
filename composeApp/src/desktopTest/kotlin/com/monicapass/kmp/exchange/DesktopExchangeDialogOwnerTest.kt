package com.monicapass.kmp.exchange

import java.awt.Component
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class DesktopExchangeDialogOwnerTest {
    @Test fun openAndSaveCreateDialogsOwnedByTheApplicationAndCancelWithoutWriting() = runBlocking {
        lateinit var root: JFrame
        SwingUtilities.invokeAndWait { root = JFrame("Synthetic picker owner") }
        var dialogs = 0
        val gateway = DesktopExchangeFileGateway(root) {
            object : JFileChooser() {
                private fun inspectDialog(parent: Component?): Int {
                    assertSame(root, parent)
                    val dialog = super.createDialog(parent)
                    try {
                        assertSame(root, dialog.owner)
                        assertTrue(dialog.isModal)
                        dialogs++
                        return CANCEL_OPTION
                    } finally { dialog.dispose() }
                }
                override fun showOpenDialog(parent: Component?): Int {
                    assertEquals(if (dialogs == 0) FILES_ONLY else DIRECTORIES_ONLY, fileSelectionMode)
                    return inspectDialog(parent)
                }
                override fun showSaveDialog(parent: Component?) = inspectDialog(parent)
            }
        }
        try {
            assertNull(gateway.open(emptyList()))
            assertNull(gateway.save(ExchangeSaveRequest("synthetic.txt", byteArrayOf(1), "text/plain")))
            assertNull(gateway.chooseFolder())
            assertEquals(3, dialogs)
        } finally { SwingUtilities.invokeAndWait { root.dispose() } }
    }
}
