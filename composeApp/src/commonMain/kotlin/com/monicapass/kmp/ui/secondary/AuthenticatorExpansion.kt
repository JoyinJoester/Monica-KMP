package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock

/**
 * Single-driver critically damped spring expansion. Keeps collapsing content pointer-blocked
 * until settled, reverses smoothly mid-flight, and snaps cleanly when reduced motion toggles.
 */
@Composable
internal fun AuthenticatorExpandableContent(expanded: Boolean, reduceAnimations: Boolean, content: @Composable () -> Unit) {
    val clock = rememberMonicaExpansionClock(expanded = expanded, reduceAnimations = reduceAnimations)
    MonicaExpandableBody(
        clock = clock,
        interactive = expanded,
        content = content,
    )
}
