package com.monicapass.kmp.presentation

import kotlin.test.*

class DesktopToolStateTest {
    @Test fun reopeningTheSameToolNeverAuthorizesAnotherSessionOrLockedState() {
        val state = DesktopToolState()
        state.open(5)
        assertTrue(state.isOpenFor(true, 5))
        assertFalse(state.isOpenFor(false, 5))
        assertFalse(state.isOpenFor(true, 6))
        state.open(5)
        state.close()
        assertFalse(state.isOpenFor(true, 5))
    }
    @Test fun nativeInvalidationIsSynchronousAndStaleDisposalCannotRemoveNewCloser() {
        val state = DesktopToolState(); val events = mutableListOf<String>()
        state.open(5)
        val oldDisposal = state.attachNative { events += "old" }
        state.close()
        assertEquals(listOf("old"), events)
        state.open(6)
        state.attachNative { events += "new" }
        oldDisposal()
        state.close()
        assertEquals(listOf("old", "new"), events)
        assertFalse(state.isOpenFor(true, 6))
    }
}
