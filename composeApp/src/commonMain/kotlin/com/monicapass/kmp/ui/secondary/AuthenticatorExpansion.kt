package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment

/** Preserves original expansion timing and snaps to the endpoint if reduced motion changes. */
@Composable
internal fun AuthenticatorExpandableContent(expanded: Boolean, reduceAnimations: Boolean, content: @Composable () -> Unit) {
    val visibility = remember(reduceAnimations) { MutableTransitionState(expanded) }
    visibility.targetState = expanded
    AnimatedVisibility(
        visibleState = visibility,
        enter = if (reduceAnimations) EnterTransition.None else
            expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), expandFrom = Alignment.Top) +
                fadeIn(tween(150, easing = LinearOutSlowInEasing)),
        exit = if (reduceAnimations) ExitTransition.None else
            shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), shrinkTowards = Alignment.Top) +
                fadeOut(tween(150, easing = FastOutLinearInEasing)),
        label = "authenticatorExpansion",
    ) { content() }
}
