package com.monicapass.kmp.ui.secondary

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.monicapass.kmp.domain.VaultBillingAddressData
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal object WalletBillingCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun fields(raw: String): JsonObject = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: JsonObject(if (raw.isBlank()) emptyMap() else mapOf("streetAddress" to JsonPrimitive(raw)))
    fun value(raw: String, name: String): String = (fields(raw)[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun edit(raw: String, name: String, value: String): String = JsonObject(fields(raw) + (name to JsonPrimitive(value))).toString()
    fun useCommon(raw: String, address: VaultBillingAddressData): String = JsonObject(fields(raw) + mapOf(
        "streetAddress" to JsonPrimitive(address.streetAddress), "apartment" to JsonPrimitive(address.apartment),
        "city" to JsonPrimitive(address.city), "stateProvince" to JsonPrimitive(address.stateProvince),
        "postalCode" to JsonPrimitive(address.postalCode), "country" to JsonPrimitive(address.country))).toString()
}

@Composable
internal fun WalletBillingEditor(raw: String, common: VaultBillingAddressData?, onChange: (String) -> Unit) {
    listOf("streetAddress" to Res.string.migration_wallet_street_address, "apartment" to Res.string.migration_wallet_apartment,
        "city" to Res.string.migration_wallet_city, "stateProvince" to Res.string.migration_wallet_state_province,
        "postalCode" to Res.string.migration_wallet_postal_code, "country" to Res.string.migration_wallet_country).forEach { (name, label) ->
        WalletMigrationInput(WalletMigrationField(label, WalletBillingCodec.value(raw, name), { onChange(WalletBillingCodec.edit(raw, name, it)) }))
    }
    if (common != null) TextButton(onClick = { onChange(WalletBillingCodec.useCommon(raw, common)) }) {
        Text(stringResource(Res.string.migration_wallet_common_account_billing_use_saved))
    }
    if (raw.isNotBlank()) TextButton(onClick = { onChange("") }) { Text(stringResource(Res.string.migration_wallet_remove_billing_address)) }
}
