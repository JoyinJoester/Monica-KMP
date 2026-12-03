package com.monicapass.kmp.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale

internal val LocalMaterialMotionEnabled = staticCompositionLocalOf { true }

@Composable
internal fun materialMotionEnabled(): Boolean = LocalMaterialMotionEnabled.current &&
    (!com.monicapass.kmp.ui.desktop.isDesktopUi || com.monicapass.kmp.ui.desktop.LocalDesktopMotionEnabled.current) &&
    (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) > 0f

/** Material's own motion contract also governs components when the user reduces motion. */
internal object ReducedMaterialMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}
