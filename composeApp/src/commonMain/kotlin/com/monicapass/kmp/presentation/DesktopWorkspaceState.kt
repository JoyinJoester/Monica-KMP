package com.monicapass.kmp.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Process-memory editor state only. Never serialized; locking drops values and callbacks. */
class DesktopWorkspaceState {
    var enabled = false
    var suspending = false
    private data class Slot(val name: String, val keys: List<Any?>)
    private val values = mutableMapOf<Slot, Any?>()
    private data class DirtyEditor(val dirty: Boolean, val token: Any?)
    private val dirtyEditors = mutableMapOf<String, DirtyEditor>()
    var hasUnsavedChanges by mutableStateOf(false)
        private set
    var leaveConfirmationVisible by mutableStateOf(false)
        private set
    private var pendingLeave: (() -> Unit)? = null
    val retainsOnDispose: Boolean get() = enabled && suspending
    val retainedValueCount: Int get() = values.size
    var editorGeneration by mutableIntStateOf(0)
        private set

    @Suppress("UNCHECKED_CAST")
    fun <T> retain(name: String, keys: List<Any?>, initial: () -> T): T {
        if (!enabled) return initial()
        val slot = Slot(name, keys)
        if (!values.containsKey(slot)) {
            // One active editor tree; drop previous versions of a keyed slot.
            values.keys.filter { it.name == name && it != slot }.forEach(values::remove)
            check(values.size < 256) { "Too many active editor slots" }
            values[slot] = initial()
        }
        return values[slot] as T
    }
    fun track(owner: String, dirty: Boolean, token: Any? = null) {
        if (!enabled) return
        dirtyEditors[owner] = DirtyEditor(dirty, token)
        hasUnsavedChanges = dirtyEditors.values.any { it.dirty }
    }
    fun releaseValue(name: String, keys: List<Any?>) {
        if (!retainsOnDispose) values.remove(Slot(name, keys))
    }
    fun releaseValue(name: String, keys: List<Any?>, expected: Any?) {
        val slot = Slot(name, keys)
        if (!retainsOnDispose && values[slot] === expected) values.remove(slot)
    }
    fun release(owner: String, token: Any? = null) {
        if (retainsOnDispose) return
        if (dirtyEditors[owner]?.token === token) dirtyEditors.remove(owner)
        hasUnsavedChanges = dirtyEditors.values.any { it.dirty }
    }
    fun requestLeave(action: () -> Unit) {
        if (enabled && hasUnsavedChanges) {
            pendingLeave = action
            leaveConfirmationVisible = true
        } else action()
    }
    fun cancelLeave() { pendingLeave = null; leaveConfirmationVisible = false }
    fun discardAndLeave() {
        val action = pendingLeave
        resetEditors()
        action?.invoke()
    }
    fun resetEditors() {
        editorGeneration++
        values.keys.filterNot { it.name.startsWith("shell.") }.forEach(values::remove)
        dirtyEditors.clear(); hasUnsavedChanges = false
        pendingLeave = null; leaveConfirmationVisible = false; suspending = false
    }
    fun clear() {
        editorGeneration++
        values.clear(); dirtyEditors.clear(); hasUnsavedChanges = false
        pendingLeave = null; leaveConfirmationVisible = false; suspending = false
    }
}
