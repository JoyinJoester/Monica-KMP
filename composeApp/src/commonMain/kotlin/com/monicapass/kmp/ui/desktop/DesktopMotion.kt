package com.monicapass.kmp.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.material3.MaterialTheme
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
    val entranceSpec = if (modal) MaterialTheme.motionScheme.defaultSpatialSpec<Float>() else MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    var firstComposition by remember { mutableStateOf(true) }
    val progress = remember(routeKey) { Animatable(if (motion && (modal || !firstComposition)) 0f else 1f) }
    SideEffect { firstComposition = false }
    LaunchedEffect(progress, motion) {
        if (motion) progress.animateTo(1f, entranceSpec)
        else progress.snapTo(1f)
    }
    return Modifier.graphicsLayer {
        val remaining = if (motion) 1f - progress.value else 0f
        translationY = (if (modal) 10.dp else 7.dp).toPx() * remaining
        // Pages stay fully opaque to avoid a flash on every selection. Only modal surfaces scale.
        scaleX = if (modal) 1f - .025f * remaining else 1f
        scaleY = scaleX
    }
}

/** Expressive pointer feedback; disabling motion settles immediately, including mid-animation. */
@Composable
internal fun desktopFeedback(target: Float, enabled: Boolean = true): State<Float> {
    val motion = desktopMotionEnabled() && enabled
    val animated = animateFloatAsState(
        targetValue = target,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "DesktopFeedback",
    )
    return if (motion) animated else rememberUpdatedState(target)
}
