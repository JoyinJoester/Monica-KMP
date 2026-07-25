package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import com.monicapass.kmp.platform.NoOpSensitiveClipboard
import com.monicapass.kmp.platform.SensitiveClipboard

val LocalSensitiveClipboard = staticCompositionLocalOf<SensitiveClipboard> {
    NoOpSensitiveClipboard
}
