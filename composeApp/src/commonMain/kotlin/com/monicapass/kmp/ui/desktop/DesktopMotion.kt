package com.monicapass.kmp.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

internal val LocalDesktopMotionEnabled = staticCompositionLocalOf { true }

@Composable
internal fun desktopMotionEnabled(): Boolean {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    return isDesktopUi && LocalDesktopMotionEnabled.current && scale > 0f
}

/** Transforms only the current content. Never owns an outgoing page or delays its disposal. */
@Composable
internal fun rememberDesktopEntrance(
    routeKey: Any,
    enabled: Boolean = true,
    modal: Boolean = false,
): Modifier {
    if (!isDesktopUi) return Modifier
    val motion = desktopMotionEnabled() && enabled
    var firstComposition by remember { mutableStateOf(true) }
    val progress = remember(routeKey) { Animatable(if (motion && (modal || !firstComposition)) 0f else 1f) }
    SideEffect { firstComposition = false }
    LaunchedEffect(progress, motion) {
        if (motion) progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
        else progress.snapTo(1f)
    }
    return Modifier.graphicsLayer {
        val remaining = if (motion) 1f - progress.value else 0f
        translationY = 6.dp.toPx() * remaining
        // Pages stay fully opaque to avoid a flash on every selection. Only modal surfaces scale.
        scaleX = if (modal) 1f - .015f * remaining else 1f
        scaleY = scaleX
    }
}

/** Small pointer feedback; disabling motion settles immediately, including mid-animation. */
@Composable
internal fun desktopFeedback(target: Float, enabled: Boolean = true): State<Float> {
    val motion = desktopMotionEnabled() && enabled
    val animated = animateFloatAsState(target, if (motion) tween(120) else snap(), label = "DesktopFeedback")
    return if (motion) animated else rememberUpdatedState(target)
}
