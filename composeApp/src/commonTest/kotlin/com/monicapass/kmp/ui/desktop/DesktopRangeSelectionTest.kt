package com.monicapass.kmp.ui.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopRangeSelectionTest {
    @Test fun shiftUsesVisibleOrderAndControlKeepsOtherVisibleSelections() {
        val ids = listOf("c", "a", "d", "b")
        assertEquals(setOf("a", "d", "b"), desktopRangeSelection(ids, setOf("c", "hidden"), "a", "b", false, true).ids)
        assertEquals(setOf("c", "a", "d", "b"), desktopRangeSelection(ids, setOf("c", "hidden"), "a", "b", true, true).ids)
    }
    @Test fun reverseRangeAndMissingAnchorAreBoundedToCurrentFilter() {
        assertEquals(setOf("a", "b", "c"), desktopRangeSelection(listOf("a", "b", "c"), emptySet(), "c", "a", false, true).ids)
        assertEquals(DesktopSelection(setOf("c"), "c"), desktopRangeSelection(listOf("b", "c"), setOf("a"), "a", "c", false, true))
    }
    @Test fun controlTogglesAndUnknownIdCannotSelectOrRetainHiddenItems() {
        assertEquals(setOf("b"), desktopRangeSelection(listOf("a", "b"), setOf("a", "b"), "a", "a", true, false).ids)
        assertEquals(DesktopSelection(setOf("b"), null), desktopRangeSelection(listOf("b"), setOf("hidden", "b"), "hidden", "missing", true, true))
    }
}
