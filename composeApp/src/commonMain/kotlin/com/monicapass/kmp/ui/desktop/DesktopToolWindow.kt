package com.monicapass.kmp.ui.desktop

import androidx.compose.runtime.Composable

/** Nonmodal native child. Its content is independently gated by the active session. */
@Composable
expect fun DesktopToolWindow(
    title: String,
    protected: Boolean,
    interfaceScalePercent: Int,
    onClose: () -> Unit,
    attachClose: (() -> Unit) -> (() -> Unit),
    content: @Composable (activateMain: () -> Unit) -> Unit,
)
