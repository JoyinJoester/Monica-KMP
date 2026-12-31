package com.monicapass.kmp.ui.secondary

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.WalletBillingCodec
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun WalletBillingEditor(raw: String, common: VaultBillingAddressData?, onChange: (String) -> Unit) {
    val fields = remember(raw) { WalletBillingCodec.fields(raw) }
    listOf("streetAddress" to Res.string.migration_wallet_street_address, "apartment" to Res.string.migration_wallet_apartment,
        "addressLine3" to Res.string.migration_wallet_document_address_line_3, "district" to Res.string.migration_wallet_wallet_district,
        "city" to Res.string.migration_wallet_city, "stateProvince" to Res.string.migration_wallet_state_province,
        "postalCode" to Res.string.migration_wallet_postal_code, "country" to Res.string.migration_wallet_country).forEach { (name, label) ->
        WalletMigrationInput(WalletMigrationField(label, WalletBillingCodec.value(fields, name), { onChange(WalletBillingCodec.edit(raw, name, it)) }))
    }
    if (common != null) TextButton(onClick = { onChange(WalletBillingCodec.useCommon(raw, common)) }) {
        Text(stringResource(Res.string.migration_wallet_common_account_billing_use_saved))
    }
    if (raw.isNotBlank()) TextButton(onClick = { onChange("") }) { Text(stringResource(Res.string.migration_wallet_remove_billing_address)) }
}
