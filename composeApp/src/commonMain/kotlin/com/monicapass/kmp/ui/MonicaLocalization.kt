package com.monicapass.kmp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.monicapass.kmp.presentation.VaultLanguage

// A static local invalidates the whole resource-backed subtree when it changes,
// including stringResource calls, while keeping remember/rememberSaveable state.
private val LocalResourceLanguage = staticCompositionLocalOf { VaultLanguage.SYSTEM }

@Composable
fun MonicaResourceProvider(
    language: VaultLanguage,
    content: @Composable () -> Unit,
) {
    remember(language) {
        applyPlatformLanguage(language)
        Unit
    }
    CompositionLocalProvider(
        LocalResourceLanguage provides language,
        LocalLayoutDirection provides if (platformLanguageIsRtl(language)) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

internal expect fun applyPlatformLanguage(language: VaultLanguage)

internal expect fun platformLanguageIsRtl(language: VaultLanguage): Boolean
