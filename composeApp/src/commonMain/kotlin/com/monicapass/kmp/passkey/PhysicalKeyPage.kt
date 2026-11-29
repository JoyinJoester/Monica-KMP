package com.monicapass.kmp.passkey

import androidx.compose.runtime.Composable

@Composable
internal expect fun PhysicalKeyPage(isCurrent: () -> Boolean, onBack: () -> Unit)
