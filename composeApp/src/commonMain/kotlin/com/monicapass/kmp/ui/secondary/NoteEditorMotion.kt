package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

internal data class NoteEditorMotion(val fromFullScreen: Boolean, val toFullScreen: Boolean, val progress: Float) {
    val running: Boolean get() = fromFullScreen != toFullScreen
    val saveFabAlpha: Float get() = when {
        !running -> if (toFullScreen) 0f else 1f
        toFullScreen -> (1f - progress * 1.25f).coerceIn(0f, 1f)
        else -> ((progress - .3f) / .7f).coerceIn(0f, 1f)
    }
}

@Composable
internal fun rememberNoteEditorMotion(fullScreen: Boolean, enabled: Boolean): NoteEditorMotion {
    var settled by remember { mutableStateOf(fullScreen) }
    // A new target must be at zero in its first composition, before LaunchedEffect
    // runs. Reusing the previous 1f value briefly renders the final target frame.
    val progress = remember(fullScreen) { Animatable(if (settled == fullScreen) 1f else 0f) }
    LaunchedEffect(fullScreen, enabled) {
        if (settled != fullScreen) {
            if (enabled) progress.animateTo(1f, tween(320)) else progress.snapTo(1f)
            settled = fullScreen
        }
    }
    return if (enabled) NoteEditorMotion(settled, fullScreen, progress.value)
        else NoteEditorMotion(fullScreen, fullScreen, 1f)
}

/** Both layers share the editor draft; only their layout and original 320 ms transform differ. */
@Composable
internal fun NoteEditorModeLayers(motion: NoteEditorMotion, modifier: Modifier = Modifier,
    content: @Composable (Boolean) -> Unit) {
    Box(modifier) {
        if (motion.running) {
            Box(Modifier.graphicsLayer {
                alpha = 1f - motion.progress
                scaleX = 1f - .06f * motion.progress
                scaleY = scaleX
            }.clearAndSetSemantics {}) { content(motion.fromFullScreen) }
            Box(Modifier.graphicsLayer {
                alpha = motion.progress
                scaleX = .96f + .04f * motion.progress
                scaleY = scaleX
            }.clearAndSetSemantics {}) { content(motion.toFullScreen) }
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            })
        } else content(motion.toFullScreen)
    }
}

@Composable
internal fun EditorInteractionGate(blocked: Boolean, content: @Composable () -> Unit) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(blocked) { if (blocked) focus.clearFocus(force = true) }
    Box {
        Box(if (blocked) Modifier.clearAndSetSemantics {} else Modifier) { content() }
        if (blocked) Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        })
    }
}
