package com.monicapass.kmp.ui

import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.isDialogAnimationEnabled

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun configurePlatformDialogPolicy() {
    // Compose 1.13 retains a rendered dialog snapshot during its exit animation.
    // Password/QR dialogs must disappear immediately when their owner is revoked.
    // Our desktop modal entrance already supplies its own spatial animation.
    // Revisit this temporary upstream flag when upgrading Compose again.
    ComposeUiFlags.isDialogAnimationEnabled = false
}
