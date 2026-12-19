package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.maskBankCardNumberForPreview
import monica_kmp.composeapp.generated.resources.*
import com.monicapass.kmp.ui.components.SensitiveDetailField

@Composable
internal fun WalletMigrationCopyField(label: String, value: String, hidden: Boolean = false, copyValue: String = value) =
    SensitiveDetailField(label, value, hidden, copyValue)

internal fun walletCardSuffix(number: String): String {
    val digits = number.filter(Char::isDigit)
    return if (digits.length > 4) "•••• ${digits.takeLast(4)}" else "••••"
}

@Composable
internal fun WalletBankNumberField(number: String) {
    if (number.isBlank()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val stacked = scale > 1.25f || maxWidth < 332.dp
        val shortMask = maxWidth < 210.dp * scale + (if (stacked) 12.dp else 150.dp)
        SensitiveDetailField(
            org.jetbrains.compose.resources.stringResource(Res.string.migration_wallet_card_number),
            number.chunked(4).joinToString(" "), hidden = true, copyValue = number,
            maskedValue = if (shortMask || number.count(Char::isDigit) <= 4) walletCardSuffix(number) else maskBankCardNumberForPreview(number),
        )
    }
}
