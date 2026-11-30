package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.Composable
import com.monicapass.kmp.presentation.VaultAppState
import org.jetbrains.compose.resources.StringResource

internal expect val quickSetupDescription: StringResource

@Composable
internal expect fun PlatformQuickSetup(state: VaultAppState)
