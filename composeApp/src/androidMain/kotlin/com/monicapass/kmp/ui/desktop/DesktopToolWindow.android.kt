package com.monicapass.kmp.ui.desktop

import androidx.compose.runtime.Composable

@Composable
actual fun DesktopToolWindow(title: String, protected: Boolean, interfaceScalePercent: Int, onClose: () -> Unit,
    attachClose: (() -> Unit) -> (() -> Unit), content: @Composable (activateMain: () -> Unit) -> Unit) = Unit
