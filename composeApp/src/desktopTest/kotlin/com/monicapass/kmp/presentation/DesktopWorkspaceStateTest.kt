package com.monicapass.kmp.presentation

import org.junit.Test
import kotlin.test.*

class DesktopWorkspaceStateTest {
    @Test fun disabledWorkspaceDoesNotRetainEditorValuesOrDelayLeaving() {
        val workspace = DesktopWorkspaceState()
        var created = 0
        assertEquals(1, workspace.retain("draft", emptyList()) { ++created })
        assertEquals(2, workspace.retain("draft", emptyList()) { ++created })
        workspace.track("editor", true)
        var left = false
        workspace.requestLeave { left = true }
        assertTrue(left)
        assertFalse(workspace.hasUnsavedChanges)
        assertEquals(0, workspace.retainedValueCount)
    }

    @Test fun suspendedDisposalRetainsSameValueAndDirtyStateUntilNormalDisposal() {
        val workspace = DesktopWorkspaceState().apply { enabled = true }
        val draft = StringBuilder("Synthetic unsaved value")
        assertSame(draft, workspace.retain("draft", listOf("entry")) { draft })
        workspace.track("editor", true)
        workspace.suspending = true
        workspace.releaseValue("draft", listOf("entry"))
        workspace.release("editor")
        assertTrue(workspace.retainsOnDispose)
        assertTrue(workspace.hasUnsavedChanges)
        assertSame(draft, workspace.retain<Any>("draft", listOf("entry")) { error("Must restore the active draft") })
        workspace.suspending = false
        workspace.releaseValue("draft", listOf("entry"))
        workspace.release("editor")
        assertEquals(0, workspace.retainedValueCount)
        assertFalse(workspace.hasUnsavedChanges)
    }

    @Test fun entryKeyReplacementDropsOldValueAndOldDisposalCannotRemoveNewValue() {
        val workspace = DesktopWorkspaceState().apply { enabled = true }
        val old = Any()
        val current = Any()
        workspace.retain("draft", listOf("old")) { old }
        assertSame(current, workspace.retain("draft", listOf("current")) { current })
        assertEquals(1, workspace.retainedValueCount)
        workspace.releaseValue("draft", listOf("old"))
        assertSame(current, workspace.retain<Any>("draft", listOf("current")) { error("Current editor remains active") })
        assertEquals(1, workspace.retainedValueCount)
    }

    @Test fun cancellingLeaveKeepsDraftAndRevokesDeferredAction() {
        val workspace = DesktopWorkspaceState().apply { enabled = true }
        val draft = Any()
        workspace.retain("draft", emptyList()) { draft }
        workspace.track("editor", true)
        var invoked = 0
        workspace.requestLeave { invoked++ }
        assertTrue(workspace.leaveConfirmationVisible)
        assertEquals(0, invoked)
        workspace.cancelLeave()
        assertFalse(workspace.leaveConfirmationVisible)
        assertTrue(workspace.hasUnsavedChanges)
        assertSame(draft, workspace.retain<Any>("draft", emptyList()) { error("Cancel must retain edits") })
        workspace.discardAndLeave()
        assertEquals(0, invoked, "A cancelled leave callback cannot run later")
    }

    @Test fun discardClearsSensitiveSlotsBeforeInvokingLatestLeaveExactlyOnce() {
        val workspace = DesktopWorkspaceState().apply { enabled = true; suspending = true }
        workspace.retain("draft", emptyList()) { "Synthetic secret" }
        workspace.track("editor", true)
        var oldInvocations = 0
        var currentInvocations = 0
        workspace.requestLeave { oldInvocations++ }
        workspace.requestLeave {
            assertEquals(0, workspace.retainedValueCount)
            assertFalse(workspace.hasUnsavedChanges)
            assertFalse(workspace.suspending)
            currentInvocations++
        }
        workspace.discardAndLeave()
        workspace.discardAndLeave()
        assertEquals(0, oldInvocations)
        assertEquals(1, currentInvocations)
    }

    @Test fun lockClearRevokesAllValuesDirtyOwnersAndDeferredCallbacks() {
        val workspace = DesktopWorkspaceState().apply { enabled = true; suspending = true }
        workspace.retain("password", listOf("entry")) { "Synthetic password" }
        workspace.retain("attachment", listOf("owner")) { byteArrayOf(1, 2) }
        workspace.track("password", true)
        workspace.track("wallet", false)
        var invoked = false
        workspace.requestLeave { invoked = true }
        workspace.clear()
        workspace.discardAndLeave()
        assertFalse(invoked)
        assertFalse(workspace.leaveConfirmationVisible)
        assertFalse(workspace.hasUnsavedChanges)
        assertFalse(workspace.suspending)
        assertEquals(0, workspace.retainedValueCount)
        assertEquals("Fresh draft", workspace.retain("password", listOf("entry")) { "Fresh draft" })
    }

    @Test fun retainedSlotsAreBoundedAndCleanOwnerDoesNotHideAnotherDirtyEditor() {
        val workspace = DesktopWorkspaceState().apply { enabled = true }
        repeat(256) { workspace.retain("slot-$it", emptyList()) { it } }
        assertFailsWith<IllegalStateException> { workspace.retain("overflow", emptyList()) { 0 } }
        assertEquals(256, workspace.retainedValueCount)
        workspace.track("password", true)
        workspace.track("wallet", false)
        workspace.release("wallet")
        assertTrue(workspace.hasUnsavedChanges)
        workspace.release("password")
        assertFalse(workspace.hasUnsavedChanges)
    }
}
