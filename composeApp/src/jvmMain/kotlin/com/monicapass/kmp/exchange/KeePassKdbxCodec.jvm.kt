package com.monicapass.kmp.exchange

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.Credentials
import app.keemobile.kotpass.database.KeePassDatabase
import app.keemobile.kotpass.database.decode
import app.keemobile.kotpass.database.modifiers.binaries
import app.keemobile.kotpass.database.modifiers.modifyBinaries
import app.keemobile.kotpass.models.BinaryData
import app.keemobile.kotpass.models.BinaryReference
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.providers.keepass.encodeNative
import com.monicapass.kmp.providers.keepass.withBoundedBytes
import java.util.Base64
import app.keemobile.kotpass.models.Entry
import app.keemobile.kotpass.models.EntryFields
import app.keemobile.kotpass.models.EntryValue
import app.keemobile.kotpass.models.Group
import app.keemobile.kotpass.models.Meta
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val MAX_KDBX_BYTES = 256 * 1024 * 1024
private const val FIELD_APP_PACKAGE = "App Package Name"
private const val FIELD_APP_NAME = "App Name"
private const val FIELD_EMAIL = "Email"
private const val FIELD_PHONE = "Phone"
private const val FIELD_ADDRESS = "Address"
private const val FIELD_CITY = "City"
private const val FIELD_STATE = "State"
private const val FIELD_POSTAL = "Postal Code"
private const val FIELD_COUNTRY = "Country"
private const val FIELD_CARD_NUMBER = "Card Number"
private const val FIELD_CARD_HOLDER = "Card Holder"
private const val FIELD_CARD_EXPIRY = "Card Expiry"
private const val FIELD_CARD_CVV = "Card CVV"
private const val FIELD_LOGIN_TYPE = "MonicaLoginType"
private const val FIELD_SSO_PROVIDER = "SSO Provider"
private const val FIELD_WIFI_DATA = "MonicaWifiData"
private const val FIELD_AUTHENTICATOR = "TOTP Seed"
private const val FIELD_MONICA_ID = "MonicaKmpId"
private const val FIELD_MONICA_KIND = "MonicaKmpKind"
private const val FIELD_MONICA_PAYLOAD = "MonicaKmpPayload"
private const val KIND_PASSWORD = "PASSWORD"
private const val KIND_SECURE_ITEM = "SECURE_ITEM"
private const val KIND_PASSKEY = "PASSKEY"

private val standardFields = setOf("Title", "UserName", "Password", "URL", "Notes")
private val mappedFields = standardFields + setOf(
    FIELD_APP_PACKAGE,
    FIELD_APP_NAME,
    FIELD_EMAIL,
    FIELD_PHONE,
    FIELD_ADDRESS,
    FIELD_CITY,
    FIELD_STATE,
    FIELD_POSTAL,
    FIELD_COUNTRY,
    FIELD_CARD_NUMBER,
    FIELD_CARD_HOLDER,
    FIELD_CARD_EXPIRY,
    FIELD_CARD_CVV,
    FIELD_LOGIN_TYPE,
    FIELD_SSO_PROVIDER,
    FIELD_WIFI_DATA,
    FIELD_AUTHENTICATOR,
    FIELD_MONICA_ID,
    FIELD_MONICA_KIND,
    FIELD_MONICA_PAYLOAD,
)

private val decodeLock = Any()
private val payloadJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

actual fun decodeKeePassKdbx(
    encoded: ByteArray,
    credentials: KdbxCredentials,
    databaseId: Long,
    importedAtEpochMillis: Long,
): PortableVaultData {
    require(encoded.size <= MAX_KDBX_BYTES) { "KDBX file is too large" }
    val database = synchronized(decodeLock) {
        KeePassDatabase.decode(ByteArrayInputStream(encoded), credentials.toKotpass())
    }
    val entries = mutableListOf<VaultEntry>()
    val secureItems = mutableListOf<VaultSecureItem>()
    val passkeys = mutableListOf<VaultPasskey>()
    val payloads = linkedMapOf<String, String>()
    var total = 0L
    fun attachments(entry: Entry, stored: List<VaultAttachment>): List<VaultAttachment> {
        val active = stored.filterNot { it.isDeleted }
        if (active.map { it.fileName }.distinct().size != active.size ||
            entry.binaries.map { it.name }.distinct().size != entry.binaries.size ||
            active.any { row -> entry.binaries.none { it.name == row.fileName } }) attachmentFailure()
        return stored.filter { it.isDeleted } + entry.binaries.mapIndexed { index, ref ->
            val binary = database.binaries[ref.hash] ?: attachmentFailure()
            binary.withBoundedBytes(MAX_ATTACHMENT) { bytes ->
                total += bytes.size
                if (bytes.size > MAX_ATTACHMENT || total > 2L * MAX_ATTACHMENT) attachmentFailure()
                val row = active.singleOrNull { it.fileName == ref.name } ?: VaultAttachment(
                    id = "kdbx:${entry.uuid}:$index", source = VaultAttachment.SOURCE_LOCAL,
                    fileName = ref.name, sizeBytes = bytes.size.toLong(), createdAtEpochMillis = importedAtEpochMillis,
                    updatedAtEpochMillis = importedAtEpochMillis,
                )
                checkAttachment(row, bytes)
                val text = Base64.getEncoder().encodeToString(bytes)
                if (payloads.put(row.id, text)?.let { it != text } == true) attachmentFailure()
                row.copy(localPath = null, wrappedCek = null)
            }
        }
    }
    fun add(entry: Entry, groupPath: String?, category: String, deleted: Boolean) {
        when (val decoded = entry.toDomainItem(databaseId, groupPath, category, deleted, importedAtEpochMillis)) {
            is DecodedKdbxItem.Password -> entries += decoded.value.copy(attachments = attachments(entry, decoded.value.attachments))
            is DecodedKdbxItem.SecureItem -> secureItems += decoded.value.copy(attachments = attachments(entry, decoded.value.attachments))
            is DecodedKdbxItem.Passkey -> {
                if (entry.binaries.isNotEmpty()) attachmentFailure()
                passkeys += decoded.value
            }
        }
    }
    fun walk(group: Group, parentPath: String?, inRecycleBin: Boolean) {
        val groupPath = parentPath?.let { "$it/${group.name}" } ?: group.name
        val deleted = inRecycleBin || database.content.meta.recycleBinUuid == group.uuid
        group.entries.forEach { entry ->
            add(entry, groupPath, group.name, deleted)
        }
        group.groups.forEach { child -> walk(child, groupPath, deleted) }
    }
    database.content.group.groups.forEach { group -> walk(group, null, false) }
    database.content.group.entries.forEach { entry ->
        add(entry, null, "未分类", false)
    }
    return PortableVaultData(
        exportedAtEpochMillis = importedAtEpochMillis,
        entries = entries,
        secureItems = secureItems,
        passkeys = passkeys,
        attachmentPayloads = payloads,
    )
}

actual fun encodeKeePassKdbx(
    data: PortableVaultData,
    credentials: KdbxCredentials,
    databaseName: String,
): ByteArray = writeKdbx(data, credentials, databaseName, android = false)

internal actual fun encodeAndroidKdbx(data: PortableVaultData, credentials: KdbxCredentials): ByteArray =
    writeKdbx(data, credentials, "Monica", android = true)

private fun writeKdbx(data: PortableVaultData, credentials: KdbxCredentials, databaseName: String, android: Boolean): ByteArray {
    data.validate()
    if (data.androidBackupExtras.isNotEmpty()) throw TransferBlocked(TransferIssue.INCOMPLETE)
    val binaries = mutableListOf<BinaryData>()
    val used = hashSetOf<String>()
    var total = 0L
    fun Entry.withAttachments(rows: List<VaultAttachment>): Entry {
        val names = hashSetOf<String>()
        return copy(binaries = rows.filterNot { it.isDeleted }.map { row ->
            if (!names.add(row.fileName)) attachmentFailure()
            val text = data.attachmentPayloads[row.id] ?: attachmentFailure()
            if (text.length > 45 * 1024 * 1024) attachmentFailure()
            val bytes = Base64.getDecoder().decode(text)
            total += bytes.size
            if (total > 2L * MAX_ATTACHMENT) attachmentFailure()
            checkAttachment(row, bytes)
            used += row.id
            val binary = BinaryData.Uncompressed(true, bytes)
            binaries += binary
            BinaryReference(binary.hash, row.fileName)
        })
    }
    val credential = credentials.toKotpass()
    val base = KeePassDatabase.Ver4x.create(
        rootName = databaseName.ifBlank { "Monica" },
        meta = Meta(generator = "Monica", name = databaseName),
        credentials = credential,
    )
    val categoryNames = data.categories.associate { it.id to it.name }
    val records = buildList {
        data.entries.forEach { value ->
            val entry = value.toKeePassEntry(android).withAttachments(value.attachments)
            val path = value.keepassGroupPath ?: value.categoryId?.let(categoryNames::get) ?: value.category
            add(KdbxExportRecord(entry, path, value.isDeleted))
        }
        data.secureItems.forEach { value ->
            val path = value.keepassGroupPath
                ?: value.categoryId?.let(categoryNames::get)
                ?: "Secure Items/${value.itemType.name}"
            val entry = if (android) value.androidEntry() else value.toKeePassEntry()
            add(KdbxExportRecord(entry.withAttachments(value.attachments), path, value.isDeleted))
        }
        data.passkeys.forEach { value ->
            val path = value.keepassGroupPath ?: value.categoryId?.let(categoryNames::get) ?: "Passkeys"
            add(KdbxExportRecord(if (android) value.androidEntry() else value.toKeePassEntry(), path, false))
        }
    }
    if (used != data.attachmentPayloads.keys || data.secureItems.any { item ->
        item.imageReferences.any { id -> item.attachments.none { it.id == id && !it.isDeleted } }
    }) attachmentFailure()
    val activeRecords = records.filterNot(KdbxExportRecord::deleted)
    val deletedRecords = records.filter(KdbxExportRecord::deleted)
    val grouped = activeRecords.groupBy { it.groupPath.takeIf(String::isNotBlank) ?: "未分类" }
    val groups = grouped.entries.map { (path, groupRecords) ->
        buildFlatGroup(path, groupRecords.map(KdbxExportRecord::entry))
    }.toMutableList()
    var meta = base.content.meta
    if (deletedRecords.isNotEmpty()) {
        val recycle = Group.createRecycleBin("Recycle Bin").copy(
            entries = deletedRecords.map(KdbxExportRecord::entry),
        )
        groups += recycle
        meta = meta.copy(recycleBinEnabled = true, recycleBinUuid = recycle.uuid)
    }
    val database = base.copy(
        content = base.content.copy(
            meta = meta,
            group = base.content.group.copy(groups = groups),
        ),
    )
    return database.modifyBinaries { binaries.associateBy { binary -> binary.hash } }
        .encodeNative(MAX_KDBX_BYTES)
}

private const val MAX_ATTACHMENT = 32 * 1024 * 1024
private fun attachmentFailure(): Nothing = throw TransferBlocked(TransferIssue.ATTACHMENTS)

private fun checkAttachment(row: VaultAttachment, bytes: ByteArray) {
    if (row.source != VaultAttachment.SOURCE_LOCAL || row.id.isBlank() || row.fileName.isBlank() ||
        row.sizeBytes != bytes.size.toLong() || bytes.size > MAX_ATTACHMENT) attachmentFailure()
    if (row.sha256Hex != null) {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        if (!digest.equals(row.sha256Hex, true)) attachmentFailure()
    }
}

private data class KdbxExportRecord(
    val entry: Entry,
    val groupPath: String,
    val deleted: Boolean,
)

private sealed interface DecodedKdbxItem {
    data class Password(val value: VaultEntry) : DecodedKdbxItem
    data class SecureItem(val value: VaultSecureItem) : DecodedKdbxItem
    data class Passkey(val value: VaultPasskey) : DecodedKdbxItem
}

private fun Entry.toDomainItem(
    databaseId: Long,
    groupPath: String?,
    category: String,
    deleted: Boolean,
    importedAtEpochMillis: Long,
): DecodedKdbxItem {
    if (field(FIELD_MONICA_KIND).isEmpty()) {
        when (field("MonicaItemType").uppercase()) {
            "PASSKEY" -> return DecodedKdbxItem.Passkey(androidPasskey(importedAtEpochMillis).copy(
                keepassDatabaseId = databaseId, keepassGroupPath = groupPath))
            "TOTP", "NOTE", "BANK_CARD", "DOCUMENT", "BILLING_ADDRESS", "PAYMENT_ACCOUNT" ->
                return DecodedKdbxItem.SecureItem(androidSecureItem(importedAtEpochMillis).copy(
                    keepassDatabaseId = databaseId, keepassGroupPath = groupPath, keepassEntryUuid = uuid.toString(),
                    isDeleted = deleted, deletedAtEpochMillis = importedAtEpochMillis.takeIf { deleted }))
        }
    }
    val payload = field(FIELD_MONICA_PAYLOAD)
    return when (field(FIELD_MONICA_KIND)) {
        KIND_SECURE_ITEM -> {
            require(payload.isNotBlank()) { "Monica secure-item payload is missing" }
            val value = payloadJson.decodeFromString<VaultSecureItem>(payload).copy(
                keepassDatabaseId = databaseId,
                keepassGroupPath = groupPath,
                keepassEntryUuid = uuid.toString(),
                isDeleted = deleted,
                deletedAtEpochMillis = importedAtEpochMillis.takeIf { deleted },
            )
            DecodedKdbxItem.SecureItem(value)
        }
        KIND_PASSKEY -> {
            require(payload.isNotBlank()) { "Monica passkey payload is missing" }
            val original = payloadJson.decodeFromString<VaultPasskey>(payload)
            val value = if (original.software) {
                require(original.signCount == 0L && original.isBackupEligible)
                com.monicapass.kmp.passkey.PortablePasskeyCrypto.validate(original)
                original.copy(keepassDatabaseId = databaseId, keepassGroupPath = groupPath, syncStatus = "NONE")
            } else original.copy(
                privateKeyReference = "keepass-import-pending:$databaseId:$uuid",
                keepassDatabaseId = databaseId,
                keepassGroupPath = groupPath,
                syncStatus = "MATERIAL_REQUIRED",
                passkeyMode = VaultPasskey.MODE_KEEPASS,
            )
            DecodedKdbxItem.Passkey(value)
        }
        KIND_PASSWORD -> {
            if (payload.isBlank()) {
                DecodedKdbxItem.Password(toVaultEntry(databaseId, groupPath, category, deleted, importedAtEpochMillis))
            } else {
                DecodedKdbxItem.Password(
                    payloadJson.decodeFromString<VaultEntry>(payload).copy(
                        keepassDatabaseId = databaseId,
                        keepassGroupPath = groupPath,
                        keepassEntryUuid = uuid.toString(),
                        isDeleted = deleted,
                        deletedAtEpochMillis = importedAtEpochMillis.takeIf { deleted },
                    ),
                )
            }
        }
        else -> DecodedKdbxItem.Password(toVaultEntry(databaseId, groupPath, category, deleted, importedAtEpochMillis))
    }
}

private fun KdbxCredentials.toKotpass(): Credentials {
    val passwordValue = password?.let(EncryptedValue::fromString)
    return when {
        passwordValue != null && keyFileBytes != null -> Credentials.from(passwordValue, keyFileBytes.copyOf())
        passwordValue != null -> Credentials.from(passwordValue)
        else -> Credentials.from(checkNotNull(keyFileBytes).copyOf())
    }
}

private fun Entry.toVaultEntry(
    databaseId: Long,
    groupPath: String?,
    category: String,
    deleted: Boolean,
    importedAtEpochMillis: Long,
): VaultEntry {
    val customFields = fields.entries
        .filter { (name, value) -> name !in mappedFields && name !in androidPasswordFields && !value.isEmpty() }
        .mapIndexed { index, (name, value) ->
            VaultCustomField(
                id = "kdbx:${uuid}:$index",
                title = name,
                value = value.content,
                isProtected = value is EntryValue.Encrypted,
                sortOrder = index,
            )
        }
    val history = history.mapIndexedNotNull { index, old ->
        old.fields.password?.content?.takeIf(String::isNotEmpty)?.let { password ->
            VaultPasswordHistoryEntry(
                id = "kdbx-history:${old.uuid}:$index",
                password = password,
                lastUsedAtEpochMillis = importedAtEpochMillis,
            )
        }
    }
    return VaultEntry(
        id = field(FIELD_MONICA_ID).ifBlank { "kdbx:$uuid" },
        title = field("Title").ifBlank { "未命名" },
        username = field("UserName"),
        password = field("Password"),
        website = field("URL"),
        notes = field("Notes"),
        category = category.ifBlank { "未分类" },
        createdAtEpochMillis = importedAtEpochMillis,
        updatedAtEpochMillis = importedAtEpochMillis,
        appPackageName = field(FIELD_APP_PACKAGE),
        appName = field(FIELD_APP_NAME),
        email = field(FIELD_EMAIL),
        phone = field(FIELD_PHONE),
        addressLine = field(FIELD_ADDRESS),
        city = field(FIELD_CITY),
        state = field(FIELD_STATE),
        zipCode = field(FIELD_POSTAL),
        country = field(FIELD_COUNTRY),
        creditCardNumber = field(FIELD_CARD_NUMBER),
        creditCardHolder = field(FIELD_CARD_HOLDER),
        creditCardExpiry = field(FIELD_CARD_EXPIRY),
        creditCardCVV = field(FIELD_CARD_CVV),
        authenticatorKey = field("otp").ifBlank { field(FIELD_AUTHENTICATOR) },
        hasAuthenticator = field("otp").isNotEmpty() || field(FIELD_AUTHENTICATOR).isNotEmpty(),
        isFavorite = field("MonicaIsFavorite").toBoolean(),
        isArchived = field("MonicaIsArchived").toBoolean(),
        sshKeyData = androidSshData(),
        loginType = field(FIELD_LOGIN_TYPE).ifBlank { VaultEntry.LOGIN_TYPE_PASSWORD },
        ssoProvider = field(FIELD_SSO_PROVIDER),
        wifiMetadata = field(FIELD_WIFI_DATA),
        keepassDatabaseId = databaseId,
        keepassGroupPath = groupPath,
        keepassEntryUuid = uuid.toString(),
        isDeleted = deleted,
        deletedAtEpochMillis = importedAtEpochMillis.takeIf { deleted },
        customFields = customFields,
        passwordHistory = history,
    )
}

private fun VaultEntry.toKeePassEntry(android: Boolean): Entry {
    fun plain(value: String) = EntryValue.Plain(value)
    fun protected(value: String) = EntryValue.Encrypted(EncryptedValue.fromString(value))
    val values = linkedMapOf<String, EntryValue>(
        "Title" to plain(title),
        "UserName" to plain(username),
        "Password" to protected(password),
        "URL" to plain(website),
        "Notes" to plain(notes),
    )
    if (android) {
        legacyAndroidId?.let { values["MonicaLocalId"] = plain(it.toString()) }
        if (isFavorite) values["MonicaIsFavorite"] = plain("true")
        if (isArchived) values["MonicaIsArchived"] = plain("true")
        if (sshKeyData.isNotBlank()) values.putAll(androidSshFields(sshKeyData))
    } else {
        values[FIELD_MONICA_ID] = plain(id)
        values[FIELD_MONICA_KIND] = plain(KIND_PASSWORD)
        values[FIELD_MONICA_PAYLOAD] = protected(payloadJson.encodeToString(this))
    }
    fun add(name: String, value: String, secret: Boolean = false) {
        if (value.isNotBlank()) values[name] = if (secret) protected(value) else plain(value)
    }
    add(FIELD_APP_PACKAGE, appPackageName)
    add(FIELD_APP_NAME, appName)
    add(FIELD_EMAIL, email)
    add(FIELD_PHONE, phone)
    add(FIELD_ADDRESS, addressLine)
    add(FIELD_CITY, city)
    add(FIELD_STATE, state)
    add(FIELD_POSTAL, zipCode)
    add(FIELD_COUNTRY, country)
    add(FIELD_CARD_NUMBER, creditCardNumber, true)
    add(FIELD_CARD_HOLDER, creditCardHolder)
    add(FIELD_CARD_EXPIRY, creditCardExpiry)
    add(FIELD_CARD_CVV, creditCardCVV, true)
    val uri = android && authenticatorKey.startsWith("otpauth://", ignoreCase = true)
    add(if (uri) "otp" else FIELD_AUTHENTICATOR, authenticatorKey, true)
    add(FIELD_LOGIN_TYPE, loginType)
    add(FIELD_SSO_PROVIDER, ssoProvider)
    add(FIELD_WIFI_DATA, wifiMetadata, true)
    customFields.filter { it.shouldPersist() && !it.isInternalMonicaField() && it.title !in values }.forEach { field ->
        values[field.title] = if (field.isProtected) protected(field.value) else plain(field.value)
    }
    return Entry(
        uuid = keepassEntryUuid?.let { value -> runCatching { UUID.fromString(value) }.getOrNull() }
            ?: UUID.nameUUIDFromBytes(id.encodeToByteArray()),
        fields = EntryFields.of(*values.entries.map { it.key to it.value }.toTypedArray()),
        history = passwordHistory.map { old ->
            Entry(
                uuid = UUID.nameUUIDFromBytes(old.id.encodeToByteArray()),
                fields = EntryFields.of(
                    "Title" to plain(title),
                    "UserName" to plain(username),
                    "Password" to protected(old.password),
                    "URL" to plain(website),
                    "Notes" to plain(notes),
                ),
            )
        },
    )
}

private fun VaultSecureItem.toKeePassEntry(): Entry {
    fun plain(value: String) = EntryValue.Plain(value)
    fun protected(value: String) = EntryValue.Encrypted(EncryptedValue.fromString(value))
    val username = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> authenticator?.accountName.orEmpty()
        VaultSecureItemType.BANK_CARD -> bankCard?.cardholderName.orEmpty()
        VaultSecureItemType.DOCUMENT -> document?.fullName.orEmpty()
        VaultSecureItemType.BILLING_ADDRESS -> billingAddress?.fullName.orEmpty()
        VaultSecureItemType.PAYMENT_ACCOUNT -> paymentAccount?.accountName.orEmpty()
        VaultSecureItemType.NOTE -> ""
    }
    val password = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> authenticator?.secret.orEmpty()
        VaultSecureItemType.BANK_CARD -> bankCard?.cardNumber.orEmpty()
        VaultSecureItemType.DOCUMENT -> document?.documentNumber.orEmpty()
        VaultSecureItemType.PAYMENT_ACCOUNT -> paymentAccount?.accountId.orEmpty()
        VaultSecureItemType.NOTE,
        VaultSecureItemType.BILLING_ADDRESS,
        -> ""
    }
    val url = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> authenticator?.link.orEmpty()
        VaultSecureItemType.PAYMENT_ACCOUNT -> paymentAccount?.website.orEmpty()
        else -> ""
    }
    val displayNotes = when (itemType) {
        VaultSecureItemType.NOTE -> note?.content.orEmpty()
        else -> notes
    }
    val values = linkedMapOf<String, EntryValue>(
        "Title" to plain(title),
        "UserName" to plain(username),
        "Password" to protected(password),
        "URL" to plain(url),
        "Notes" to plain(displayNotes),
        FIELD_MONICA_ID to plain(id),
        FIELD_MONICA_KIND to plain(KIND_SECURE_ITEM),
        FIELD_MONICA_PAYLOAD to protected(payloadJson.encodeToString(this)),
    )
    if (itemType == VaultSecureItemType.AUTHENTICATOR) {
        values[FIELD_AUTHENTICATOR] = protected(authenticator?.secret.orEmpty())
    }
    bankCard?.cvv?.takeIf(String::isNotBlank)?.let { values[FIELD_CARD_CVV] = protected(it) }
    return Entry(
        uuid = keepassEntryUuid?.let { value -> runCatching { UUID.fromString(value) }.getOrNull() }
            ?: UUID.nameUUIDFromBytes("secure-item:$id".encodeToByteArray()),
        fields = EntryFields.of(*values.entries.map { it.key to it.value }.toTypedArray()),
    )
}

private fun VaultPasskey.toKeePassEntry(): Entry {
    require(signCount == 0L)
    if (software) {
        require(isBackupEligible)
        com.monicapass.kmp.passkey.PortablePasskeyCrypto.validate(this)
    }
    fun plain(value: String) = EntryValue.Plain(value)
    fun protected(value: String) = EntryValue.Encrypted(EncryptedValue.fromString(value))
    val values = linkedMapOf<String, EntryValue>(
        "Title" to plain(displayTitle()),
        "UserName" to plain(userName),
        "Password" to protected(""),
        "URL" to plain(rpId),
        "Notes" to plain(notes),
        FIELD_MONICA_ID to plain(id),
        FIELD_MONICA_KIND to plain(KIND_PASSKEY),
        FIELD_MONICA_PAYLOAD to protected(payloadJson.encodeToString(this)),
    )
    return Entry(
        uuid = UUID.nameUUIDFromBytes("passkey:$id".encodeToByteArray()),
        fields = EntryFields.of(*values.entries.map { it.key to it.value }.toTypedArray()),
    )
}

private fun Entry.field(name: String): String = fields[name]?.content.orEmpty()

private fun buildFlatGroup(path: String, entries: List<Entry>): Group {
    val normalized = path.trim('/').ifBlank { "未分类" }
    return Group(
        uuid = UUID.nameUUIDFromBytes("group:$normalized".encodeToByteArray()),
        name = normalized,
        entries = entries,
    )
}
