package com.monicapass.kmp.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

val LocalStartupSearchRequest = staticCompositionLocalOf<(() -> Boolean)?> { null }
