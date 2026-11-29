package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** Hosts supply actual activity/window focus; previews remain active by default. */
val LocalAppResumed = staticCompositionLocalOf { true }

/** Only Android's owned document picker may retain its existing result lease. */
val LocalRetainMdbxSelection = staticCompositionLocalOf { false }
