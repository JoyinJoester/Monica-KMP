package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.Composable
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.qs_welcome_description
import org.jetbrains.compose.resources.StringResource

internal actual val quickSetupDescription: StringResource get() = Res.string.qs_welcome_description

@Composable
internal actual fun PlatformQuickSetup(state: VaultAppState) = QuickSetupMigrationScreen(state)
