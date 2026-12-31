package com.monicapass.kmp.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private val walletJson = Json { ignoreUnknownKeys = true }

/**
 * Filters exposed by the Android card-wallet page.  Provider-specific IDs are
 * kept on [VaultSecureItem], so the same predicate is used by the list UI and
 * by search/filter tests without depending on Compose.
 */
enum class WalletSourceFilter {
    ALL,
    MONICA,
    FAVORITES,
    UNCATEGORIZED,
    KEEPASS,
    MDBX,
    BITWARDEN,
}

fun VaultSecureItem.matchesWalletSource(filter: WalletSourceFilter): Boolean {
    val isKeePass = keepassDatabaseId != null
    val isMdbx = mdbxDatabaseId != null
    val isBitwarden = bitwardenVaultId != null
    val isLocal = !isKeePass && !isMdbx && !isBitwarden
    return when (filter) {
        WalletSourceFilter.ALL -> true
        WalletSourceFilter.MONICA -> isLocal
        WalletSourceFilter.FAVORITES -> isFavorite
        WalletSourceFilter.UNCATEGORIZED -> categoryId == null
        WalletSourceFilter.KEEPASS -> isKeePass
        WalletSourceFilter.MDBX -> isMdbx
        WalletSourceFilter.BITWARDEN -> isBitwarden
    }
}

fun VaultSecureItem.walletSourceLabel(): String {
    val providers = listOf(
        bitwardenVaultId != null,
        keepassDatabaseId != null,
        mdbxDatabaseId != null,
    ).count { it }
    if (providers > 1) return "来源冲突"
    return when {
        bitwardenVaultId != null -> "Bitwarden"
        keepassDatabaseId != null -> "KeePass"
        mdbxDatabaseId != null -> "MDBX"
        else -> "Monica"
    }
}

fun VaultSecureItem.walletSyncLabel(): String? {
    // KeePass and MDBX are storage providers, not a live synchronization
    // session in the current Desktop adapter. Only Bitwarden carries a
    // meaningful sync state here; showing “已同步” for the other providers
    // would present a capability that is not running.
    if (bitwardenVaultId == null) {
        return null
    }
    return when (syncStatus.uppercase()) {
        "PENDING" -> "待同步"
        "SYNCING" -> "同步中"
        "SYNCED" -> "已同步"
        "FAILED" -> "同步失败"
        "CONFLICT" -> "存在冲突"
        else -> if (bitwardenLocalModified) "待同步" else null
    }
}

/**
 * Privacy-safe representation used by passive document list cards. Detail
 * pages remain responsible for explicit reveal/copy actions.
 */
fun maskDocumentNumberForPreview(number: String, type: VaultDocumentType): String {
    val trimmed = number.trim()
    if (trimmed.isBlank()) return "••••"

    return when (type) {
        VaultDocumentType.ID_CARD -> trimmed.take(3) + "••••••••••••"
        VaultDocumentType.PASSPORT -> if (trimmed.length >= 5) {
            "${trimmed.take(2)}•••••${trimmed.takeLast(3)}"
        } else {
            "••••"
        }
        VaultDocumentType.DRIVER_LICENSE -> if (trimmed.length >= 8) {
            "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
        } else {
            "••••"
        }
        VaultDocumentType.SOCIAL_SECURITY -> if (trimmed.length >= 4) {
            "${trimmed.take(2)}••••••${trimmed.takeLast(2)}"
        } else {
            "••••"
        }
        VaultDocumentType.OTHER -> if (trimmed.length >= 4) {
            "••••${trimmed.takeLast(4)}"
        } else {
            "••••"
        }
    }
}

/** Android's list-card representation: a fixed mask with only the last four digits. */
fun maskBankCardNumberForPreview(number: String): String {
    val digits = number.filter(Char::isDigit)
    if (digits.length < 4) return "****"
    return "**** **** **** ${digits.takeLast(4)}"
}

internal object WalletBillingCodec {
    private val aliases = mapOf(
        "fullName" to listOf("name"),
        "company" to listOf("organization"),
        "streetAddress" to listOf("address1", "addressLine1"),
        "apartment" to listOf("address2", "addressLine2"),
        "addressLine3" to listOf("address3"),
        "stateProvince" to listOf("state", "province", "region"),
        "postalCode" to listOf("zip", "zipCode"),
    )

    fun fields(raw: String): JsonObject = runCatching { walletJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: JsonObject(if (raw.isBlank()) emptyMap() else mapOf("streetAddress" to JsonPrimitive(raw)))

    fun value(fields: JsonObject, name: String): String {
        fun text(key: String) = (fields[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        return text(name) ?: aliases[name]?.firstNotNullOfOrNull(::text).orEmpty()
    }

    fun edit(raw: String, name: String, value: String) = update(raw, mapOf(name to value))

    fun useCommon(raw: String, address: VaultBillingAddressData) = update(raw, mapOf(
        "streetAddress" to address.streetAddress, "apartment" to address.apartment,
        "addressLine3" to address.addressLine3, "district" to address.district,
        "city" to address.city, "stateProvince" to address.stateProvince,
        "postalCode" to address.postalCode, "country" to address.country,
    ))

    private fun update(raw: String, changes: Map<String, String>): String {
        val result = fields(raw).toMutableMap()
        for ((name, value) in changes) {
            val replacement = JsonPrimitive(value)
            result[name] = replacement
            // Keep existing legacy keys in sync, including explicit clears.
            for (alias in aliases[name].orEmpty()) {
                if (result[alias] is JsonPrimitive) result[alias] = replacement
            }
        }
        return JsonObject(result).toString()
    }
}

/** Formats the JSON billing-address payload used by the Android card model. */
fun formatWalletBillingAddress(raw: String): String {
    if (raw.isBlank()) return ""
    val fields = WalletBillingCodec.fields(raw.trim())
    fun value(name: String) = WalletBillingCodec.value(fields, name)
    return listOf(
        value("fullName"), value("company"), value("streetAddress"), value("apartment"), value("addressLine3"),
        listOf(value("district"), value("city"), value("stateProvince"))
            .filter(String::isNotBlank).joinToString(", "),
        listOf(value("postalCode"), value("country"))
            .filter(String::isNotBlank).joinToString(" "),
    ).filter(String::isNotBlank).joinToString("\n")
}

/**
 * Search fields mirror WalletListItem.matchesSearchQuery in the Android
 * source. The secure item is already decrypted in memory while unlocked.
 */
fun walletSearchMatches(item: VaultSecureItem, query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isBlank()) return true

    val values = buildList {
        add(item.title)
        add(item.notes)
        item.bankCard?.let { card ->
            addAll(
                listOf(
                    card.cardNumber,
                    card.bankName,
                    card.cardholderName,
                    card.nickname,
                    card.brand,
                    card.expiryMonth,
                    card.expiryYear,
                    card.iban,
                    card.swiftBic,
                    card.routingNumber,
                    card.accountNumber,
                    card.branchCode,
                    card.currency,
                    card.customerServicePhone,
                ),
            )
        }
        item.document?.let { document ->
            addAll(
                listOf(
                    document.documentNumber,
                    document.fullName,
                    document.firstName,
                    document.middleName,
                    document.lastName,
                    document.issuedBy,
                    document.nationality,
                    document.country,
                    document.ssn,
                    document.passportNumber,
                    document.licenseNumber,
                    document.username,
                    document.email,
                    document.phone,
                ),
            )
        }
        item.billingAddress?.let { address ->
            addAll(
                listOf(
                    address.fullName,
                    address.company,
                    address.streetAddress,
                    address.apartment,
                    address.city,
                    address.stateProvince,
                    address.postalCode,
                    address.country,
                    address.phone,
                    address.email,
                ),
            )
        }
        item.paymentAccount?.let { account ->
            addAll(
                listOf(
                    account.provider,
                    account.accountName,
                    account.accountHolderName,
                    account.email,
                    account.phone,
                    account.username,
                    account.accountId,
                    account.maskedAccountNumber,
                    account.linkedCardLast4,
                    account.routingNumber,
                    account.iban,
                    account.swiftBic,
                    account.billingAddress,
                    account.website,
                    account.currency,
                    account.notes,
                ),
            )
        }
    }

    if (values.any { it.contains(normalized, ignoreCase = true) }) return true

    // Card numbers are commonly entered with spaces or dashes while the
    // stored value may use a different formatting convention.
    val compactQuery = normalized.filter(Char::isDigit)
    return compactQuery.length >= 4 && item.bankCard?.cardNumber
        ?.filter(Char::isDigit)
        ?.contains(compactQuery) == true
}

data class WalletDraftValidation(
    val canSave: Boolean,
    val message: String? = null,
)

fun validateWalletDraft(
    type: VaultSecureItemType,
    bankCard: VaultBankCardData,
    document: VaultDocumentData,
    address: VaultBillingAddressData,
    payment: VaultPaymentAccountData,
): WalletDraftValidation = when (type) {
    VaultSecureItemType.BANK_CARD -> if (bankCard.cardNumber.isNotBlank()) {
        WalletDraftValidation(true)
    } else {
        WalletDraftValidation(false, "银行卡号不能为空")
    }
    VaultSecureItemType.DOCUMENT -> if (document.documentNumber.isNotBlank()) {
        WalletDraftValidation(true)
    } else {
        WalletDraftValidation(false, "证件号码不能为空")
    }
    VaultSecureItemType.BILLING_ADDRESS -> if (address.hasMeaningfulValue()) {
        WalletDraftValidation(true)
    } else {
        WalletDraftValidation(false, "至少填写一个地址或联系方式字段")
    }
    VaultSecureItemType.PAYMENT_ACCOUNT -> if (payment.hasMeaningfulValue()) {
        WalletDraftValidation(true)
    } else {
        WalletDraftValidation(false, "至少填写一个支付账户字段")
    }
    else -> WalletDraftValidation(false, "钱包项目类型无效")
}

fun VaultBillingAddressData.hasMeaningfulValue(): Boolean = listOf(
    fullName,
    company,
    streetAddress,
    apartment,
    city,
    stateProvince,
    postalCode,
    country,
    phone,
    email,
).any(String::isNotBlank) || customFields.any { it.label.isNotBlank() }

fun VaultPaymentAccountData.hasMeaningfulValue(): Boolean = listOf(
    provider,
    accountName,
    accountHolderName,
    email,
    phone,
    username,
    accountId,
    maskedAccountNumber,
    linkedCardLast4,
    routingNumber,
    iban,
    swiftBic,
    billingAddress,
    website,
    currency,
    notes,
).any(String::isNotBlank) || customFields.any { it.label.isNotBlank() }

fun List<VaultSecureField>.normalizedWalletFields(): List<VaultSecureField> = map {
    it.copy(label = it.label.trim())
}.filter { it.label.isNotBlank() }

fun deriveWalletTitle(
    type: VaultSecureItemType,
    requestedTitle: String,
    bankCard: VaultBankCardData,
    document: VaultDocumentData,
    address: VaultBillingAddressData,
    payment: VaultPaymentAccountData,
): String {
    requestedTitle.trim().takeIf(String::isNotBlank)?.let { return it }
    return when (type) {
        VaultSecureItemType.BANK_CARD -> listOf(
            bankCard.bankName,
            bankCard.nickname,
            bankCard.cardholderName,
        ).firstOrNull(String::isNotBlank) ?: "银行卡"
        VaultSecureItemType.DOCUMENT -> document.fullName.trim().ifBlank {
            documentTypeLabel(document.documentType)
        }
        VaultSecureItemType.BILLING_ADDRESS -> listOf(
            address.fullName,
            address.streetAddress,
        ).firstOrNull(String::isNotBlank) ?: "账单地址"
        VaultSecureItemType.PAYMENT_ACCOUNT -> listOf(
            payment.provider,
            payment.accountName,
        ).firstOrNull(String::isNotBlank) ?: paymentTypeLabel(payment.paymentType)
        else -> "钱包项目"
    }
}

fun documentTypeLabel(type: VaultDocumentType): String = when (type) {
    VaultDocumentType.ID_CARD -> "身份证"
    VaultDocumentType.PASSPORT -> "护照"
    VaultDocumentType.DRIVER_LICENSE -> "驾驶证"
    VaultDocumentType.SOCIAL_SECURITY -> "社会保障卡"
    VaultDocumentType.OTHER -> "其他证件"
}

fun paymentTypeLabel(type: VaultPaymentAccountType): String = when (type) {
    VaultPaymentAccountType.DIGITAL_WALLET -> "数字钱包"
    VaultPaymentAccountType.BANK_ACCOUNT -> "银行账户"
    VaultPaymentAccountType.PAYMENT_APP -> "支付应用"
    VaultPaymentAccountType.BUY_NOW_PAY_LATER -> "先享后付"
    VaultPaymentAccountType.CRYPTO_WALLET -> "加密货币钱包"
    VaultPaymentAccountType.OTHER -> "支付账户"
}
