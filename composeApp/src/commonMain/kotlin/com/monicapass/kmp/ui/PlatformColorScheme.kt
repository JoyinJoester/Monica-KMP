package com.monicapass.kmp.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

@Composable
internal expect fun platformDynamicColorScheme(dark: Boolean): ColorScheme?

@Composable
internal expect fun platformSystemBarAppearance(dark: Boolean)
