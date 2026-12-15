package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultDocumentType
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class BitwardenPasskeyMaterial(
    val passkey: VaultPasskey,
    val privateKeyValue: String,
) {
    override fun toString() = "BitwardenPasskeyMaterial(<redacted>)"
}

internal expect fun bitwardenKey(record: VaultPasskey, value: String): VaultPasskey

internal fun bitwardenAlgorithm(type: String, name: String, curve: String): Int {
    require(type == "public-key" && name.equals("ECDSA", ignoreCase = true))
    return when (curve) {
        "P-256" -> -7
        "P-384" -> -35
        else -> throw IllegalArgumentException("Unsupported Bitwarden credential curve")
    }
}

data class BitwardenImportResult(
    val data: PortableVaultData,
    val passkeyMaterials: List<BitwardenPasskeyMaterial> = emptyList(),
    val skippedCipherIds: List<String> = emptyList(),
)

object BitwardenJsonCodec {
    private const val MAX_BYTES = 64 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun decode(
        encoded: ByteArray,
        vaultId: Long,
        importedAtEpochMillis: Long,
    ): BitwardenImportResult {
        require(encoded.size <= MAX_BYTES) { "Bitwarden export is too large" }
        val root = json.parseToJsonElement(encoded.decodeToString().removePrefix("\uFEFF")).jsonObject
        require(root["encrypted"]?.jsonPrimitive?.booleanOrNull != true) {
            "Encrypted Bitwarden JSON is not supported"
        }
        val folders = root.array("folders").mapNotNull { element ->
            val folder = element.jsonObject
            val id = folder.string("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            id to folder.string("name").ifBlank { "未分类" }
        }.toMap()
        val categories = folders.map { (id, name) ->
            VaultCategory(
                id = "bitwarden-folder:$id",
                name = name,
                bitwardenVaultId = vaultId,
                bitwardenFolderId = id,
            )
        }
        val passwords = mutableListOf<VaultEntry>()
        val secureItems = mutableListOf<VaultSecureItem>()
        val passkeys = mutableListOf<VaultPasskey>()
        val passkeyMaterials = mutableListOf<BitwardenPasskeyMaterial>()
        val skipped = mutableListOf<String>()

        root.array("items").forEach { element ->
            val item = element.jsonObject
            val cipherId = item.string("id").ifBlank { "local-${passwords.size + secureItems.size}" }
            val folderId = item.stringOrNull("folderId")
            val category = folderId?.let(folders::get).orEmpty().ifBlank { "未分类" }
            val common = BitwardenCommon(item, vaultId, cipherId, folderId, importedAtEpochMillis)
            when (item.int("type")) {
                1 -> {
                    val login = item.objectOrEmpty("login")
                    passwords += common.toPassword(login, item, category)
                    require(login["fido2Credentials"] == null || login["fido2Credentials"] == JsonNull || login["fido2Credentials"] is JsonArray)
                    login.array("fido2Credentials").forEach { fidoElement ->
                        val material = common.toPasskey(fidoElement.jsonObject)
                        passkeys += material.passkey
                        passkeyMaterials += material
                    }
                }
                2 -> secureItems += common.toNote(category)
                3 -> secureItems += common.toCard(category)
                4 -> secureItems += common.toIdentity(category)
                else -> skipped += cipherId
            }
        }
        return BitwardenImportResult(
            data = PortableVaultData(
                exportedAtEpochMillis = importedAtEpochMillis,
                entries = passwords,
                categories = categories,
                secureItems = secureItems,
                passkeys = passkeys,
            ),
            passkeyMaterials = passkeyMaterials,
            skippedCipherIds = skipped,
        )
    }

    fun encode(
        data: PortableVaultData,
        passkeyPrivateKeyValues: Map<String, String> = emptyMap(),
    ): ByteArray {
        data.validate()
        val passkeysByPassword = data.passkeys.groupBy(VaultPasskey::boundPasswordId)
        val unboundPasskeys = passkeysByPassword[null].orEmpty()
        require(unboundPasskeys.isEmpty()) { "Bitwarden passkeys must be bound to a login item" }
        data.passkeys.forEach { passkey ->
            require(passkey.signCount == 0L && passkey.isBackupEligible && passkey.software &&
                data.entries.any { it.id == passkey.boundPasswordId } && !passkeyPrivateKeyValues[passkey.id].isNullOrBlank()) {
                "Private key material is required to export Bitwarden passkey ${passkey.id}"
            }
        }
        val folderIds = linkedMapOf<String, String>()
        data.categories.forEach { category -> folderIds[category.id] = category.id.removePrefix("bitwarden-folder:") }
        val folders = data.categories.map { category ->
            buildJsonObject {
                put("id", folderIds.getValue(category.id))
                put("name", category.name)
            }
        }
        val items = buildList {
            data.entries.forEach { entry ->
                add(
                    entry.toBitwardenLogin(
                        folderIds = folderIds,
                        passkeys = passkeysByPassword[entry.id].orEmpty(),
                        passkeyPrivateKeyValues = passkeyPrivateKeyValues,
                    ),
                )
            }
            data.secureItems.forEach { item ->
                when (item.itemType) {
                    VaultSecureItemType.NOTE -> add(item.toBitwardenNote(folderIds))
                    VaultSecureItemType.BANK_CARD -> add(item.toBitwardenCard(folderIds))
                    VaultSecureItemType.DOCUMENT,
                    VaultSecureItemType.BILLING_ADDRESS,
                    -> add(item.toBitwardenIdentity(folderIds))
                    VaultSecureItemType.AUTHENTICATOR -> add(item.toBitwardenAuthenticator(folderIds))
                    VaultSecureItemType.PAYMENT_ACCOUNT -> add(item.toBitwardenNote(folderIds))
                }
            }
        }
        val root = buildJsonObject {
            put("encrypted", false)
            put("folders", JsonArray(folders))
            put("items", JsonArray(items))
        }
        return json.encodeToString(JsonObject.serializer(), root).encodeToByteArray().also {
            require(it.size <= MAX_BYTES) { "Bitwarden export is too large" }
        }
    }
}

private data class BitwardenCommon(
    val item: JsonObject,
    val vaultId: Long,
    val cipherId: String,
    val folderId: String?,
    val importedAt: Long,
) {
    val title = item.string("name").ifBlank { "未命名" }
    val notes = item.string("notes")
    val favorite = item.bool("favorite")
    val deleted = item.stringOrNull("deletedDate") != null

    fun toPassword(login: JsonObject, item: JsonObject, category: String): VaultEntry {
        val uris = login.array("uris").mapNotNull { it.jsonObject.string("uri").takeIf(String::isNotBlank) }
        val customFields = item.array("fields").mapIndexedNotNull { index, element ->
            val field = element.jsonObject
            val name = field.string("name").takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
            VaultCustomField(
                id = "bitwarden-field:$cipherId:$index",
                title = name,
                value = field.string("value"),
                isProtected = field.int("type") == 1,
                sortOrder = index,
            )
        }
        val history = (item.array("passwordHistory") + login.array("passwordHistory")).distinctBy { it.toString() }
            .mapIndexedNotNull { index, element ->
            val historyItem = element.jsonObject
            historyItem.string("password").takeIf(String::isNotEmpty)?.let { password ->
                VaultPasswordHistoryEntry("bitwarden-history:$cipherId:$index", password, importedAt)
            }
        }
        return VaultEntry(
            id = "bitwarden:$vaultId:$cipherId",
            title = title,
            username = login.string("username"),
            password = login.string("password"),
            website = uris.firstOrNull().orEmpty(),
            websites = uris.drop(1),
            notes = notes,
            isFavorite = favorite,
            category = category,
            authenticatorKey = login.string("totp"),
            hasAuthenticator = login.string("totp").isNotBlank(),
            createdAtEpochMillis = importedAt,
            updatedAtEpochMillis = importedAt,
            bitwardenVaultId = vaultId,
            bitwardenCipherId = cipherId,
            bitwardenFolderId = folderId,
            bitwardenRevisionDate = item.stringOrNull("revisionDate"),
            bitwardenCipherType = 1,
            isDeleted = deleted,
            deletedAtEpochMillis = importedAt.takeIf { deleted },
            customFields = customFields,
            passwordHistory = history,
            attachments = attachments(),
        )
    }

    fun toNote(category: String): VaultSecureItem = secureBase(VaultSecureItemType.NOTE).copy(
        note = VaultNoteData(content = notes),
        notes = notes,
        categoryId = folderId?.let { "bitwarden-folder:$it" },
    )

    fun toCard(category: String): VaultSecureItem {
        val card = item.objectOrEmpty("card")
        return secureBase(VaultSecureItemType.BANK_CARD).copy(
            bankCard = VaultBankCardData(
                cardNumber = card.string("number"),
                cardholderName = card.string("cardholderName"),
                expiryMonth = card.string("expMonth"),
                expiryYear = card.string("expYear"),
                cvv = card.string("code"),
                brand = card.string("brand"),
                customFields = emptyList(),
            ),
            categoryId = folderId?.let { "bitwarden-folder:$it" },
        )
    }

    fun toIdentity(category: String): VaultSecureItem {
        val identity = item.objectOrEmpty("identity")
        val fullName = listOf(identity.string("firstName"), identity.string("middleName"), identity.string("lastName"))
            .filter(String::isNotBlank).joinToString(" ")
        return secureBase(VaultSecureItemType.DOCUMENT).copy(
            document = VaultDocumentData(
                documentType = VaultDocumentType.OTHER,
                documentNumber = identity.string("passportNumber").ifBlank { identity.string("licenseNumber") },
                fullName = fullName,
                title = identity.string("title"),
                firstName = identity.string("firstName"),
                middleName = identity.string("middleName"),
                lastName = identity.string("lastName"),
                address1 = identity.string("address1"),
                address2 = identity.string("address2"),
                address3 = identity.string("address3"),
                city = identity.string("city"),
                stateProvince = identity.string("state"),
                postalCode = identity.string("postalCode"),
                country = identity.string("country"),
                company = identity.string("company"),
                email = identity.string("email"),
                phone = identity.string("phone"),
                ssn = identity.string("ssn"),
                username = identity.string("username"),
                passportNumber = identity.string("passportNumber"),
                licenseNumber = identity.string("licenseNumber"),
            ),
            categoryId = folderId?.let { "bitwarden-folder:$it" },
        )
    }

    fun toPasskey(fido: JsonObject): BitwardenPasskeyMaterial {
        require(fido.keys.all { it in BITWARDEN_PASSKEY_FIELDS }) { "Unsupported Bitwarden credential extensions" }
        val credentialId = fido.string("credentialId").also { require(it.isNotBlank()) }
        val passkey = VaultPasskey(
            id = "bitwarden-passkey:$vaultId:$cipherId:$credentialId",
            credentialId = credentialId,
            rpId = fido.string("rpId"),
            rpName = fido.string("rpName"),
            userId = fido.string("userHandle"),
            userName = fido.string("userName"),
            userDisplayName = fido.string("userDisplayName"),
            publicKeyAlgorithm = bitwardenAlgorithm(fido.string("keyType"), fido.string("keyAlgorithm"), fido.string("keyCurve")),
            publicKey = fido.string("publicKey"),
            privateKeyReference = "bitwarden-import-pending:$vaultId:$cipherId:$credentialId",
            createdAtEpochMillis = importedAt,
            lastUsedAtEpochMillis = importedAt,
            isDiscoverable = fido.bool("discoverable", true),
            isBackupEligible = true, isBackedUp = false,
            signCount = fido.string("counter").toLongOrNull()?.takeIf { it in 0..0xffff_ffffL }
                ?: error("Invalid Bitwarden credential counter"),
            boundPasswordId = "bitwarden:$vaultId:$cipherId",
            bitwardenVaultId = vaultId,
            bitwardenFolderId = folderId,
            bitwardenCipherId = cipherId,
            passkeyMode = VaultPasskey.MODE_BITWARDEN,
        )
        val key = bitwardenKey(passkey, fido.string("keyValue"))
        return BitwardenPasskeyMaterial(key, checkNotNull(key.privateKeyPkcs8))
    }

    private fun secureBase(type: VaultSecureItemType) = VaultSecureItem(
        id = "bitwarden-secure:$vaultId:$cipherId",
        itemType = type,
        title = title,
        notes = notes,
        isFavorite = favorite,
        createdAtEpochMillis = importedAt,
        updatedAtEpochMillis = importedAt,
        bitwardenVaultId = vaultId,
        bitwardenCipherId = cipherId,
        bitwardenFolderId = folderId,
        bitwardenRevisionDate = item.stringOrNull("revisionDate"),
        isDeleted = deleted,
        deletedAtEpochMillis = importedAt.takeIf { deleted },
    )

    private fun attachments(): List<VaultAttachment> = item.array("attachments").mapIndexed { index, element ->
        val attachment = element.jsonObject
        VaultAttachment(
            id = attachment.string("id").ifBlank { "bitwarden-attachment:$cipherId:$index" },
            source = VaultAttachment.SOURCE_BITWARDEN,
            fileName = attachment.string("fileName").ifBlank { "attachment" },
            mimeType = attachment.string("mimeType").ifBlank { "application/octet-stream" },
            sizeBytes = attachment.string("size").toLongOrNull()?.coerceAtLeast(0) ?: 0,
            bitwardenAttachmentId = attachment.string("id").takeIf(String::isNotBlank),
            bitwardenUrl = attachment.string("url").takeIf(String::isNotBlank),
            bitwardenFileKeyEnc = attachment.string("key").takeIf(String::isNotBlank),
            createdAtEpochMillis = importedAt,
            updatedAtEpochMillis = importedAt,
        )
    }
}

private fun VaultEntry.toBitwardenLogin(
    folderIds: Map<String, String>,
    passkeys: List<VaultPasskey>,
    passkeyPrivateKeyValues: Map<String, String>,
): JsonObject = buildJsonObject {
    put("id", bitwardenCipherId ?: id)
    bitwardenFolderId?.let { put("folderId", it) }
        ?: categoryId?.let(folderIds::get)?.let { put("folderId", it) }
    put("type", 1)
    put("name", title)
    put("notes", notes)
    put("favorite", isFavorite)
    bitwardenRevisionDate?.let { put("revisionDate", it) }
    deletedAtEpochMillis?.let { put("deletedDate", it.toString()) }
    put("passwordHistory", buildJsonArray {
        passwordHistory.forEach { history ->
            add(buildJsonObject {
                put("password", history.password)
                put("lastUsedDate", history.lastUsedAtEpochMillis.toString())
            })
        }
    })
    put("attachments", buildJsonArray {
        attachments.filterNot(VaultAttachment::isDeleted).forEach { attachment ->
            add(buildJsonObject {
                put("id", attachment.bitwardenAttachmentId ?: attachment.id)
                put("fileName", attachment.fileName)
                put("mimeType", attachment.mimeType)
                put("size", attachment.sizeBytes.toString())
                attachment.bitwardenUrl?.let { put("url", it) }
                attachment.bitwardenFileKeyEnc?.let { put("key", it) }
            })
        }
    })
    put("login", buildJsonObject {
        put("username", username)
        put("password", password)
        put("totp", authenticatorKey)
        put("uris", buildJsonArray { allWebsites.forEach { add(buildJsonObject { put("uri", it) }) } })
        put("fido2Credentials", buildJsonArray {
            passkeys.forEach { passkey ->
                add(passkey.toBitwardenFido2(passkeyPrivateKeyValues.getValue(passkey.id)))
            }
        })
    })
    put("fields", customFields.toBitwardenFields())
}

private fun VaultPasskey.toBitwardenFido2(privateKeyValue: String): JsonObject = buildJsonObject {
    put("credentialId", credentialId)
    put("keyType", "public-key")
    val key = bitwardenKey(this@toBitwardenFido2, privateKeyValue)
    put("keyAlgorithm", "ECDSA")
    put("keyCurve", if (key.publicKeyAlgorithm == -7) "P-256" else "P-384")
    put("keyValue", checkNotNull(key.privateKeyPkcs8))
    put("rpId", rpId)
    put("rpName", rpName)
    put("userHandle", userId)
    put("userName", userName)
    put("userDisplayName", userDisplayName)
    put("counter", signCount.toString())
    put("discoverable", isDiscoverable.toString())
    put("creationDate", createdAtEpochMillis.toString())
}

private fun VaultSecureItem.toBitwardenNote(folderIds: Map<String, String>): JsonObject = buildJsonObject {
    putCommonBitwarden(this@toBitwardenNote, folderIds, 2)
    put("notes", note?.content ?: paymentAccount?.notes ?: notes)
    put("secureNote", buildJsonObject { put("type", 0) })
}

private fun VaultSecureItem.toBitwardenCard(folderIds: Map<String, String>): JsonObject = buildJsonObject {
    putCommonBitwarden(this@toBitwardenCard, folderIds, 3)
    bankCard?.let { card ->
        put("card", buildJsonObject {
            put("cardholderName", card.cardholderName)
            put("brand", card.brand)
            put("number", card.cardNumber)
            put("expMonth", card.expiryMonth)
            put("expYear", card.expiryYear)
            put("code", card.cvv)
        })
    }
}

private fun VaultSecureItem.toBitwardenIdentity(folderIds: Map<String, String>): JsonObject = buildJsonObject {
    putCommonBitwarden(this@toBitwardenIdentity, folderIds, 4)
    val value = document
    val address = billingAddress
    put("identity", buildJsonObject {
        put("title", value?.title.orEmpty())
        put("firstName", value?.firstName ?: address?.fullName.orEmpty())
        put("middleName", value?.middleName.orEmpty())
        put("lastName", value?.lastName.orEmpty())
        put("address1", value?.address1 ?: address?.streetAddress.orEmpty())
        put("address2", value?.address2 ?: address?.apartment.orEmpty())
        put("city", value?.city ?: address?.city.orEmpty())
        put("state", value?.stateProvince ?: address?.stateProvince.orEmpty())
        put("postalCode", value?.postalCode ?: address?.postalCode.orEmpty())
        put("country", value?.country ?: address?.country.orEmpty())
        put("company", value?.company ?: address?.company.orEmpty())
        put("email", value?.email ?: address?.email.orEmpty())
        put("phone", value?.phone ?: address?.phone.orEmpty())
        put("ssn", value?.ssn.orEmpty())
        put("username", value?.username.orEmpty())
        put("passportNumber", value?.passportNumber.orEmpty())
        put("licenseNumber", value?.licenseNumber.orEmpty())
    })
}

private fun VaultSecureItem.toBitwardenAuthenticator(folderIds: Map<String, String>): JsonObject = buildJsonObject {
    putCommonBitwarden(this@toBitwardenAuthenticator, folderIds, 1)
    put("login", buildJsonObject {
        put("username", authenticator?.accountName.orEmpty())
        put("password", "")
        put("totp", authenticator?.secret.orEmpty())
        put("uris", JsonArray(emptyList()))
    })
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putCommonBitwarden(
    item: VaultSecureItem,
    folderIds: Map<String, String>,
    type: Int,
) {
    put("id", item.bitwardenCipherId ?: item.id)
    item.bitwardenFolderId?.let { put("folderId", it) }
        ?: item.categoryId?.let(folderIds::get)?.let { put("folderId", it) }
    put("type", type)
    put("name", item.title)
    put("notes", item.notes)
    put("favorite", item.isFavorite)
    item.bitwardenRevisionDate?.let { put("revisionDate", it) }
}

private fun List<VaultCustomField>.toBitwardenFields(): JsonArray = buildJsonArray {
    forEach { field ->
        add(buildJsonObject {
            put("name", field.title)
            put("value", field.value)
            put("type", if (field.isProtected) 1 else 0)
        })
    }
}

private fun JsonObject.array(name: String): JsonArray = this[name] as? JsonArray ?: JsonArray(emptyList())
private fun JsonObject.objectOrEmpty(name: String): JsonObject = this[name] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonObject.string(name: String): String = this[name]?.let { value ->
    if (value is JsonNull) null else value.jsonPrimitive.contentOrNull
}.orEmpty()
private fun JsonObject.stringOrNull(name: String): String? = string(name).takeIf(String::isNotBlank)
private fun JsonObject.int(name: String): Int = this[name]?.jsonPrimitive?.intOrNull ?: 0
private fun JsonObject.bool(name: String, default: Boolean = false): Boolean =
    this[name]?.jsonPrimitive?.booleanOrNull
        ?: this[name]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
        ?: default

internal val BITWARDEN_PASSKEY_FIELDS = setOf("credentialId", "keyType", "keyAlgorithm", "keyCurve", "keyValue",
    "publicKey", "rpId", "rpName", "userHandle", "userName", "userDisplayName", "counter", "discoverable", "creationDate")
