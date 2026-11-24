package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** Hosts supply actual activity/window focus; previews remain active by default. */
val LocalAppResumed = staticCompositionLocalOf { true }
