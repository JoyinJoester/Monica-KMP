package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalWindowInfo
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.platform.LocalAppResumed

/** The list disappears after the first click. Keep only its gesture and ID in the parent. */
internal class DesktopNoteActivation {
    data class Release(val position: Offset, val time: Long)
    data class Candidate(val id: String, val release: Release)
    var release: Release? = null
    var candidate: Candidate? = null

    fun arm(id: String) {
        candidate = release?.let { Candidate(id, it) }
        release = null
    }

    fun clear() { release = null; candidate = null }
}

internal val LocalDesktopNoteActivation = staticCompositionLocalOf<DesktopNoteActivation?> { null }

@Composable
internal fun DesktopNoteActivationSurface(state: VaultAppState, modifier: Modifier, content: @Composable () -> Unit) {
    val activation = remember { DesktopNoteActivation() }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val active by rememberUpdatedState(state.isUnlocked && LocalAppResumed.current && LocalWindowInfo.current.isWindowFocused)
    val detail by rememberUpdatedState(state.secondaryDetailItemId)
    val editing by rememberUpdatedState(state.isSecondaryEditorOpen)
    DisposableEffect(activation) { onDispose { activation.clear(); coordinates[0] = null } }
    LaunchedEffect(active, detail, editing) {
        if (!active || editing || detail == null || activation.candidate?.id != detail) activation.clear()
    }
    CompositionLocalProvider(LocalDesktopNoteActivation provides activation) {
        Box(modifier.fillMaxSize().onGloballyPositioned { coordinates[0] = it }.pointerInput(activation) {
            var second: DesktopNoteActivation.Candidate? = null
            var canceled = false
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull() ?: continue
                    // The app hides its Dock when the first click opens a full-page note.
                    // Container-local coordinates can move between clicks; root coordinates
                    // describe the same physical position throughout that layout change.
                    val position = runCatching { coordinates[0]?.takeIf { it.isAttached }?.localToRoot(change.position) }.getOrNull()
                    val unmodified = !event.keyboardModifiers.isCtrlPressed && !event.keyboardModifiers.isShiftPressed &&
                        !event.keyboardModifiers.isAltPressed && !event.keyboardModifiers.isMetaPressed
                    if (!active || position == null || change.type != PointerType.Mouse || !unmodified) {
                        activation.clear(); second = null; continue
                    }
                    if (change.changedToDownIgnoreConsumed()) {
                        val candidate = activation.candidate
                        activation.clear()
                        val elapsed = candidate?.let { change.uptimeMillis - it.release.time }
                        second = candidate?.takeIf {
                                event.buttons.isPrimaryPressed && !event.buttons.isSecondaryPressed && !state.isSecondaryEditorOpen && state.secondaryDetailItemId == it.id &&
                                elapsed!! in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                                (position - it.release.position).getDistance() <= viewConfiguration.touchSlop
                        }
                        canceled = false
                    }
                    val pending = second
                    if (pending != null) {
                        change.consume()
                        if (event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed) canceled = true
                        if ((position - pending.release.position).getDistance() > viewConfiguration.touchSlop ||
                            change.uptimeMillis - pending.release.time > viewConfiguration.doubleTapTimeoutMillis) canceled = true
                        if (change.changedToUpIgnoreConsumed()) {
                            second = null
                            if (!canceled && active && state.isUnlocked && !state.isSecondaryEditorOpen && state.secondaryDetailItemId == pending.id && !state.editorSaveBusy) {
                                state.openSecondaryEditor(pending.id)
                            }
                        }
                    } else if (change.changedToUpIgnoreConsumed()) {
                        // Only a child's successful onClick can arm this release. A drag cannot.
                        activation.release = DesktopNoteActivation.Release(position, change.uptimeMillis)
                    }
                    // A semantics/keyboard click must never reuse an earlier mouse release.
                    awaitPointerEvent(PointerEventPass.Final)
                    activation.release = null
                }
            }
        }) { content() }
    }
}
