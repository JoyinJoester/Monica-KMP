package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.monicapass.kmp.ui.desktop.isDesktopUi

/**
 * Same current-layer approach as Android VaultOverviewPageMotion. Only the current
 * page reads live filters and editor state; obsolete credentials are not kept for animation.
 */
@Composable
fun rememberCurrentPageMotion(routeKey: Any, enabled: Boolean = true): Modifier {
    // Desktop selections replace detail content in place; fading the live page looks like a flash.
    if (isDesktopUi) return Modifier
    var firstComposition by remember { mutableStateOf(true) }
    val state = remember(routeKey, enabled) {
        MutableTransitionState(firstComposition || !enabled).apply { targetState = true }
    }
    SideEffect { firstComposition = false }
    val transition = rememberTransition(state, label = "MonicaPage")
    val alpha = transition.animateFloat(transitionSpec = { tween(EASY_NOTES_FADE_DURATION) }, label = "MonicaPageFade") { if (it) 1f else 0f }
    val scale = transition.animateFloat(transitionSpec = { tween(EASY_NOTES_SCALE_DURATION) }, label = "MonicaPageScale") { if (it) 1f else EASY_NOTES_INITIAL_SCALE }
    return Modifier.graphicsLayer { this.alpha = alpha.value; scaleX = scale.value; scaleY = scaleX }
}
