package com.monicapass.kmp.ui.platform

import androidx.compose.ui.window.DialogProperties

/** Full-page child windows share the host's edge-to-edge layout on Android. */
internal expect fun fullScreenDialogProperties(): DialogProperties
