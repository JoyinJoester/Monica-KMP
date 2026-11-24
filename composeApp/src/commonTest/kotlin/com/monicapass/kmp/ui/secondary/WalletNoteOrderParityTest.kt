package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.VaultWalletStack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WalletNoteOrderParityTest {
    @Test fun filteredDragKeepsHiddenItemsInTheirOriginalSlots() {
        assertEquals(listOf("c", "hidden", "a", "other"),
            mergeVisibleNoteOrder(listOf("a", "hidden", "c", "other"), listOf("c", "a")))
    }

    @Test fun staleOrderKeepsEveryAvailableItemExactlyOnce() {
        assertEquals(listOf("b", "a", "new"), orderNoteItems(listOf("a", "b", "new"), listOf("missing", "b", "b")) { it })
    }

    @Test fun missingStackCoverFallsBackAndSingletonDissolves() {
        val stack = VaultWalletStack("stack", listOf("a", "a", "b", "missing"), "missing")
        assertEquals(VaultWalletStack("stack", listOf("a", "b"), "a"), stack.normalized(setOf("a", "b")))
        assertNull(stack.normalized(setOf("a")))
    }

    @Test fun originalFullscreenFabRemainsHiddenUntilExitProgressReachesThirtyPercent() {
        assertEquals(0f, NoteEditorMotion(true, false, .3f).saveFabAlpha)
        assertEquals(0f, NoteEditorMotion(false, true, .8f).saveFabAlpha)
        assertEquals(1f, NoteEditorMotion(false, false, 1f).saveFabAlpha)
    }
}
