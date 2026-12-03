package com.monicapass.kmp.ui.components

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import com.monicapass.kmp.ui.LocalMaterialMotionEnabled

/** Official shape morphing, with a static official shape for reduced motion. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MonicaLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = LoadingIndicatorDefaults.indicatorColor,
) {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    if (LocalMaterialMotionEnabled.current && scale > 0f) {
        LoadingIndicator(modifier = modifier, color = color)
    } else {
        // Keep indeterminate semantics: a static shape does not mean progress is zero.
        LoadingIndicator(progress = { 0f }, color = color,
            modifier = modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate })
    }
}
