package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

internal fun JsonObject.string(key: String, default: String? = null): String {
    val value = get(key) ?: return requireNotNull(default)
    require(value.jsonPrimitive.isString)
    return value.jsonPrimitive.content
}

internal val nearbyTypes = mapOf(
    VaultSecureItemType.AUTHENTICATOR to "totp", VaultSecureItemType.NOTE to "note",
    VaultSecureItemType.BANK_CARD to "card", VaultSecureItemType.DOCUMENT to "document-ref",
    VaultSecureItemType.BILLING_ADDRESS to "billing-address", VaultSecureItemType.PAYMENT_ACCOUNT to "payment-account",
)

private val payloadJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

internal fun VaultSecureItem.nearbyPayload() = buildJsonObject {
    val type = nearbyTypes.getValue(itemType)
    put("kind", if (type == "totp") type else itemType.name.lowercase())
    put("item_data", when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> payloadJson.encodeToString(checkNotNull(authenticator))
        VaultSecureItemType.NOTE -> payloadJson.encodeToString(checkNotNull(note))
        VaultSecureItemType.BANK_CARD -> payloadJson.encodeToString(checkNotNull(bankCard))
        VaultSecureItemType.DOCUMENT -> payloadJson.encodeToString(checkNotNull(document))
        VaultSecureItemType.BILLING_ADDRESS -> payloadJson.encodeToString(checkNotNull(billingAddress))
        VaultSecureItemType.PAYMENT_ACCOUNT -> payloadJson.encodeToString(checkNotNull(paymentAccount))
    })
    put("notes", notes)
    put("sort_order", sortOrder)
    put("is_favorite", isFavorite)
    put("created_at", createdAtEpochMillis)
    put("image_paths", Json.encodeToString(imageReferences.map { ref ->
        "device-asset:" + attachments.single { it.id == ref || it.localPath == ref }.sha256Hex
    }))
}

internal fun JsonObject.nearbySecure(type: String, id: String, title: String, now: Long): VaultSecureItem {
    val kind = nearbyTypes.entries.single { it.value == type }.key
    val raw = string("item_data")
    require(get("bound_password_entry_id")?.jsonPrimitive?.contentOrNull.isNullOrEmpty())
    val item = VaultSecureItem(id, kind, title, string("notes", ""), get("is_favorite")?.jsonPrimitive?.boolean ?: false,
        get("sort_order")?.jsonPrimitive?.int ?: 0, get("created_at")?.jsonPrimitive?.long ?: now, now)
    val data = when (kind) {
        VaultSecureItemType.AUTHENTICATOR -> item.copy(authenticator = if (raw.trimStart().startsWith("{"))
            payloadJson.decodeFromString<VaultAuthenticatorData>(raw) else if (raw.startsWith("otpauth://", true))
                requireNotNull(parseQrImport(raw, { id }, now) as? QrImportPreview.Authenticator).item.authenticator else VaultAuthenticatorData(raw))
        VaultSecureItemType.NOTE -> item.copy(note = if (raw.trimStart().startsWith("{"))
            payloadJson.decodeFromString<VaultNoteData>(raw) else VaultNoteData(raw))
        VaultSecureItemType.BANK_CARD -> item.copy(bankCard = payloadJson.decodeFromString<VaultBankCardData>(raw))
        VaultSecureItemType.DOCUMENT -> item.copy(document = payloadJson.decodeFromString<VaultDocumentData>(raw))
        VaultSecureItemType.BILLING_ADDRESS -> item.copy(billingAddress = payloadJson.decodeFromString<VaultBillingAddressData>(raw))
        VaultSecureItemType.PAYMENT_ACCOUNT -> item.copy(paymentAccount = payloadJson.decodeFromString<VaultPaymentAccountData>(raw))
    }
    require(data.nearbyEligible())
    return data.normalized(now)
}
