package com.monicapass.kmp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.monicapass.kmp.presentation.VaultLanguage

/**
 * Applies the selected application language before composing resource-backed UI.
 * Re-keying the subtree makes Compose Resources resolve strings again immediately.
 */
@Composable
fun MonicaResourceProvider(
    language: VaultLanguage,
    content: @Composable () -> Unit,
) {
    remember(language) {
        applyPlatformLanguage(language)
        Unit
    }
    key(language) {
        content()
    }
}

internal expect fun applyPlatformLanguage(language: VaultLanguage)
