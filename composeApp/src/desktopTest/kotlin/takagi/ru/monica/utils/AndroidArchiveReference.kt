package takagi.ru.monica.utils

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

// Verbatim DTOs from Android WebDavHelper; source SHA256: 350c7d052eea975008f43ae741857143404d0a87d81fa32744ec80f7504365b1
@Serializable
data class CustomFieldBackupEntry(
    val title: String = "",
    val value: String = "",
    val isProtected: Boolean = false
)

@Serializable
private data class PasswordBackupEntry(
    val id: Long = 0,
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val website: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val sortOrder: Int = 0,
    val categoryId: Long? = null,
    val categoryName: String? = null,  // 
    val appPackageName: String = "",
    val appName: String = "",
    val email: String = "",
    val phone: String = "",
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val authenticatorKey: String = "",  // 
    val passkeyBindings: String = "",   // 
    val sshKeyData: String = "",
    val passwordGroupId: String? = null,
    // 
    val loginType: String = "PASSWORD",  // : PASSWORD 
    val ssoProvider: String = "",        // SSO: GOOGLE, APPLE, FACEBOOK 
    val ssoRefEntryId: Long? = null,     // 
    val customIconType: String = "NONE",
    val customIconValue: String? = null,
    val customIconUpdatedAt: Long = 0L,
    // WIFI 条目扩展元数据（JSON 序列化的 WifiData），仅 loginType=WIFI 时有值
    val wifiMetadata: String = "",
    // 
    val customFields: List<CustomFieldBackupEntry> = emptyList(),
    val boundNoteId: Long? = null,
    val addressLine: String = "",
    val city: String = "",
    val state: String = "",
    val zipCode: String = "",
    val country: String = "",
    val creditCardNumber: String = "",
    val creditCardHolder: String = "",
    val creditCardExpiry: String = "",
    val creditCardCVV: String = "",
    val isArchived: Boolean = false,
    val archivedAt: Long? = null

)

@Serializable
data class PasswordHistoryBackupEntry(
    val entryId: Long = 0,
    val password: String = "",
    val lastUsedAt: Long = System.currentTimeMillis()
)

@Serializable
private data class NoteBackupEntry(
    val id: Long = 0,
    val title: String = "",
    val notes: String = "",
    val itemData: String = "",
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val sortOrder: Int = 0,
    val imagePaths: String = "",
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val categoryName: String? = null
)

@Serializable
private data class CardWalletBackupEntry(
    val id: Long = 0,
    val itemType: String = "",
    val title: String = "",
    val itemData: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val sortOrder: Int = 0,
    val imagePaths: String = "",
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val categoryName: String? = null
)

@Serializable
private data class TotpBackupEntry(
    val id: Long = 0,
    val title: String = "",
    val itemData: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val sortOrder: Int = 0,
    val imagePaths: String = "",
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val categoryName: String? = null
)

@Serializable
private data class CategoryBackupEntry(
    val id: Long = 0,
    val name: String = "",
    val sortOrder: Int = 0
)


/** Independent original Android DTO decoding; original production repository is read-only. */
internal object AndroidArchiveReference {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun validate(type: String, value: JsonObject): JsonObject = when (type) {
        "PASSWORD" -> json.encodeToJsonElement(json.decodeFromJsonElement<PasswordBackupEntry>(value)).jsonObject
        "NOTE" -> json.encodeToJsonElement(json.decodeFromJsonElement<NoteBackupEntry>(value)).jsonObject
        "TOTP" -> json.encodeToJsonElement(json.decodeFromJsonElement<TotpBackupEntry>(value)).jsonObject
        else -> json.encodeToJsonElement(json.decodeFromJsonElement<CardWalletBackupEntry>(value)).jsonObject
    }
    fun validatePayload(type: String, text: String): JsonObject = when (type) {
        "NOTE" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.NoteData>(text)).jsonObject
        "TOTP" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.TotpData>(text)).jsonObject
        "BANK_CARD" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.BankCardData>(text)).jsonObject
        "DOCUMENT" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.DocumentData>(text)).jsonObject
        "BILLING_ADDRESS" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.BillingAddressData>(text)).jsonObject
        "PAYMENT_ACCOUNT" -> json.encodeToJsonElement(json.decodeFromString<takagi.ru.monica.data.model.PaymentAccountData>(text)).jsonObject
        else -> error("Unsupported reference type")
    }
}
