package com.monicapass.kmp.exchange

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.models.Entry
import app.keemobile.kotpass.models.EntryFields
import app.keemobile.kotpass.models.EntryValue
import com.monicapass.kmp.domain.*
import java.util.UUID
import kotlinx.serialization.json.*

private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
private val sshNames = mapOf("algorithm" to "MonicaSshAlgorithm", "keySize" to "MonicaSshKeySize",
    "publicKeyOpenSsh" to "MonicaSshPublicKey", "privateKeyOpenSsh" to "MonicaSshPrivateKey",
    "fingerprintSha256" to "MonicaSshFingerprint", "comment" to "MonicaSshComment", "format" to "MonicaSshFormat")
internal val androidPasswordFields = sshNames.values.toSet() + setOf("otp", "MonicaLocalId", "MonicaIsFavorite", "MonicaIsArchived")
private fun secret(value: String) = EntryValue.Encrypted(EncryptedValue.fromString(value))
private fun Entry.value(name: String) = fields[name]?.content.orEmpty()
private fun entry(values: Map<String, EntryValue>) = Entry(uuid = UUID.randomUUID(),
    fields = EntryFields.of(*values.entries.map { it.key to it.value }.toTypedArray()))

internal fun androidSshFields(raw: String): Map<String, EntryValue> {
    val data = json.parseToJsonElement(raw).jsonObject
    return buildMap {
        for ((key, field) in sshNames) data[key]?.jsonPrimitive?.contentOrNull?.let { put(field, secret(it)) }
    }
}

internal fun Entry.androidSshData(): String {
    if (sshNames.values.none { it in fields }) return ""
    return buildJsonObject {
        for ((key, field) in sshNames) if (field in fields) {
            if (key == "keySize") put(key, value(field).toInt()) else put(key, value(field))
        }
    }.toString()
}

private val cardFields = mapOf("cardNumber" to "Card Number", "cardholderName" to "Card Holder", "expiryMonth" to "Expiry Month",
    "expiryYear" to "Expiry Year", "cvv" to "Card CVV", "bankName" to "Bank Name", "bankBranch" to "Bank Branch",
    "cardType" to "Card Type", "billingAddress" to "Billing Address", "brand" to "Brand", "nickname" to "Nickname",
    "validFromMonth" to "Valid From Month", "validFromYear" to "Valid From Year", "pin" to "PIN", "iban" to "IBAN",
    "swiftBic" to "SWIFT/BIC", "routingNumber" to "Routing Number", "accountNumber" to "Account Number",
    "branchCode" to "Branch Code", "currency" to "Currency", "customerServicePhone" to "Customer Service Phone")

internal fun VaultSecureItem.androidEntry(): Entry {
    val type = if (itemType == VaultSecureItemType.AUTHENTICATOR) "TOTP" else itemType.name
    val values = mutableMapOf<String, EntryValue>("Title" to EntryValue.Plain(title), "UserName" to EntryValue.Plain(""),
        "Password" to secret(""), "URL" to EntryValue.Plain(""), "Notes" to EntryValue.Plain(note?.content ?: notes),
        "MonicaItemType" to EntryValue.Plain(type))
    if (isFavorite) values["MonicaIsFavorite"] = EntryValue.Plain("true")
    val payload = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> {
            val data = requireNotNull(authenticator).copy(boundPasswordId = null, legacyBoundPasswordId = null)
            if (data.otpType == VaultOtpType.TOTP || data.otpType == VaultOtpType.HOTP) values["otp"] = secret(buildOtpAuthUri(data))
            json.encodeToString(data)
        }
        VaultSecureItemType.NOTE -> {
            values["MonicaItemNotes"] = secret(notes)
            json.encodeToString(requireNotNull(note))
        }
        VaultSecureItemType.BANK_CARD -> {
            val data = json.encodeToJsonElement(requireNotNull(bankCard)).jsonObject
            for ((key, name) in cardFields) {
                val value = data.getValue(key).jsonPrimitive.content
                if (value.isNotBlank()) values[name] = secret(value)
            }
            null
        }
        VaultSecureItemType.DOCUMENT -> json.encodeToString(requireNotNull(document))
        VaultSecureItemType.BILLING_ADDRESS -> json.encodeToString(requireNotNull(billingAddress))
        VaultSecureItemType.PAYMENT_ACCOUNT -> json.encodeToString(requireNotNull(paymentAccount))
    }
    if (payload != null) values["MonicaItemData"] = secret(payload)
    return entry(values)
}

internal fun Entry.androidSecureItem(now: Long): VaultSecureItem {
    val name = value("MonicaItemType").uppercase()
    val type = if (name == "TOTP") VaultSecureItemType.AUTHENTICATOR else VaultSecureItemType.valueOf(name)
    val base = VaultSecureItem("kdbx:$uuid", type, value("Title"), value("Notes"), value("MonicaIsFavorite").toBoolean(),
        createdAtEpochMillis = now, updatedAtEpochMillis = now)
    val data = value("MonicaItemData")
    return when (type) {
        VaultSecureItemType.AUTHENTICATOR -> {
            val auth = if (data.isBlank()) (parseQrImport(value("otp"), { base.id }, now) as QrImportPreview.Authenticator).item.authenticator
                else json.decodeFromString<VaultAuthenticatorData>(data)
            base.copy(authenticator = requireNotNull(auth).copy(boundPasswordId = null))
        }
        VaultSecureItemType.NOTE -> base.copy(note = if (data.isBlank()) VaultNoteData(base.notes) else json.decodeFromString<VaultNoteData>(data),
            notes = value("MonicaItemNotes"))
        VaultSecureItemType.BANK_CARD -> base.copy(bankCard = json.decodeFromJsonElement<VaultBankCardData>(buildJsonObject {
            for ((key, field) in cardFields) if (key != "cardType" || field in fields) put(key, value(field))
        }))
        VaultSecureItemType.DOCUMENT -> base.copy(document = json.decodeFromString<VaultDocumentData>(data))
        VaultSecureItemType.BILLING_ADDRESS -> base.copy(billingAddress = json.decodeFromString<VaultBillingAddressData>(data))
        VaultSecureItemType.PAYMENT_ACCOUNT -> base.copy(paymentAccount = json.decodeFromString<VaultPaymentAccountData>(data))
    }
}

internal fun VaultPasskey.androidEntry(): Entry {
    require(isBackupEligible)
    val raw = encodeAndroidPortablePasskey(copy(boundPasswordId = null), emptyMap())
    val data = JsonObject((raw - "boundPasswordId") + ("passkeyMode" to JsonPrimitive("KEEPASS_COMPAT")))
    val pem = "-----BEGIN PRIVATE KEY-----\n" + data.getValue("privateKeyAlias").jsonPrimitive.content.chunked(64).joinToString("\n") +
        "\n-----END PRIVATE KEY-----"
    return entry(mapOf("Title" to EntryValue.Plain(displayTitle()), "UserName" to EntryValue.Plain(userName),
        "URL" to EntryValue.Plain("https://$rpId"), "Notes" to EntryValue.Plain(notes), "Password" to secret(""),
        "MonicaItemType" to EntryValue.Plain("PASSKEY"), "MonicaPasskeyCredentialId" to EntryValue.Plain(credentialId),
        "MonicaPasskeyMode" to EntryValue.Plain("KEEPASS_COMPAT"), "MonicaPasskeyData" to secret(data.toString()),
        "Passkey" to EntryValue.Plain(""), "KPEX_PASSKEY_USERNAME" to EntryValue.Plain(userName),
        "KPEX_PASSKEY_PRIVATE_KEY_PEM" to secret(pem), "KPEX_PASSKEY_CREDENTIAL_ID" to secret(credentialId),
        "KPEX_PASSKEY_USER_HANDLE" to secret(userId), "KPEX_PASSKEY_RELYING_PARTY" to EntryValue.Plain(rpId),
        "KPEX_PASSKEY_FLAG_BE" to EntryValue.Plain(isBackupEligible.toString()), "KPEX_PASSKEY_FLAG_BS" to EntryValue.Plain(isBackedUp.toString())))
}

internal fun Entry.androidPasskey(now: Long): VaultPasskey {
    val data = json.parseToJsonElement(value("MonicaPasskeyData")).jsonObject
    return requireNotNull(decodeAndroidPortablePasskey(data, emptyMap(), now)).also { require(it.isBackupEligible && it.signCount == 0L) }
}
