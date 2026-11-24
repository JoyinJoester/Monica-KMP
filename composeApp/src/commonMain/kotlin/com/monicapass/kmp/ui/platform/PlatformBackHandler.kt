package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.Composable

/** Registers a removable back action; an enabled inner screen takes precedence. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
