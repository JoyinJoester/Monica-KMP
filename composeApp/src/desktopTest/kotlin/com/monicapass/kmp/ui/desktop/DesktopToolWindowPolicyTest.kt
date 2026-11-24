package com.monicapass.kmp.ui.desktop

import java.awt.EventQueue
import java.awt.Frame
import javax.swing.WindowConstants
import kotlin.test.*

class DesktopToolWindowPolicyTest {
    @Test fun toolFactoryCreatesAnInvisibleOwnedNonmodalWindowWithoutStealingFocus() {
        EventQueue.invokeAndWait {
            val owner = Frame()
            val tool = createDesktopToolDialog(owner)
            try {
                assertSame(owner, tool.owner)
                assertFalse(tool.isModal)
                assertFalse(tool.isVisible)
                assertFalse(tool.isAlwaysOnTop)
                assertFalse(tool.isFocused)
                assertEquals(WindowConstants.DO_NOTHING_ON_CLOSE, tool.defaultCloseOperation)
                assertTrue(tool.iconImages.isNotEmpty())
            } finally { tool.dispose(); owner.dispose() }
        }
    }
}
