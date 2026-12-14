package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import monica_kmp.composeapp.generated.resources.*
import com.monicapass.kmp.ui.components.SensitiveDetailField

@Composable
internal fun WalletMigrationCopyField(label: String, value: String, hidden: Boolean = false, copyValue: String = value) =
    SensitiveDetailField(label, value, hidden, copyValue)

@Composable
internal fun WalletBankNumberField(number: String) {
    if (number.isBlank()) return
    SensitiveDetailField(
        org.jetbrains.compose.resources.stringResource(Res.string.migration_wallet_card_number),
        number.chunked(4).joinToString(" "), hidden = true, copyValue = number,
        maskedValue = com.monicapass.kmp.domain.maskBankCardNumberForPreview(number),
    )
}
