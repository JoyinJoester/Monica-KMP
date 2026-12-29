package com.monicapass.kmp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.monicapass.kmp.domain.VaultCardFaceConfig
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultSecureField
import com.monicapass.kmp.domain.VaultWalletPassTemplate
import com.monicapass.kmp.presentation.VaultAppState

internal val LocalExtensions = staticCompositionLocalOf<ExtensionHost?> { null }

internal interface ExtensionHost {
    @Composable fun Settings(state: VaultAppState)
    @Composable fun Toolbox(state: VaultAppState, onManage: () -> Unit, onClose: () -> Unit)
    @Composable fun WalletMenu(onApply: (WalletPreset) -> Unit)
}

internal data class WalletPreset(val name: String, val face: String, val fields: List<VaultSecureField>) {
    // Materialize a normal pass. Removing a preset never removes the user's values.
    fun applyTo(draft: VaultDocumentData): VaultDocumentData {
        val existing = draft.customFields.mapTo(mutableSetOf()) { it.label.trim().lowercase() }
        return draft.copy(
            walletTemplate = VaultWalletPassTemplate.MEMBERSHIP.name,
            cardFace = draft.cardFace ?: VaultCardFaceConfig("", autoMatch = false, template = face),
            customFields = draft.customFields + fields.filter { existing.add(it.label.lowercase()) },
        )
    }
}
