package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.TransferRole.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.bitwarden.*

internal enum class TransferRole {
    TITLE, USERNAME, PASSWORD, URL, NOTES, TOTP, CUSTOM_FIELD, CONTENT_EXTENSIONS, ATTACHMENT,
    PASSWORD_HISTORY, SSH_KEY, WIFI_METADATA, SSO_PROVIDER, PASSKEY_BINDING, ICON, FAVORITE,
    SORT_ORDER, ARCHIVED, CATEGORY, ENTRY_UUID, LINK_REFS, BOUND_RELATIONS, OTHER,
}
internal enum class LoginFormat { KEEPASS, MDBX, BITWARDEN, LOCAL }

/** This temporary projection never becomes part of the UI review. */
internal class MappedLogin(val entry: VaultEntry, val retained: Set<TransferRole>, val losses: Set<TransferRole>)

private fun VaultEntry.extensions() = mapOf(
    "App Package Name" to appPackageName, "App Name" to appName, "Email" to email, "Phone" to phone,
    "Address" to addressLine, "City" to city, "State" to state, "Postal Code" to zipCode, "Country" to country,
    "Card Number" to creditCardNumber, "Card Holder" to creditCardHolder, "Card Expiry" to creditCardExpiry, "Card CVV" to creditCardCVV,
)
private val keepassExpression = Regex("""\{(?:REF:|S:|(?:TITLE|USERNAME|PASSWORD|URL|NOTES|UUID)\})""", RegexOption.IGNORE_CASE)
private val standard = setOf("Title", "UserName", "Password", "URL", "Notes")
private val extensionNames = VaultEntry("", "", "", "").extensions().keys
private fun reserved(name: String) = name.isBlank() || name.startsWith("__") || listOf("monica", "kpxc:", "otp", "timeotp", "hmacotp", "_etm_", "passkey", "keePass").any { name.startsWith(it, true) }

internal fun VaultEntry.mapLogin(format: LoginFormat, extraLosses: Set<TransferRole> = emptySet()): MappedLogin {
    val kept = mutableSetOf(TITLE)
    val lost = extraLosses.toMutableSet()
    val kp = format == LoginFormat.KEEPASS
    val bw = format == LoginFormat.BITWARDEN
    val local = format == LoginFormat.LOCAL
    fun role(role: TransferRole, present: Boolean, carries: Boolean = false) {
        if (present) (if (carries) kept else lost).add(role)
    }
    role(USERNAME, username.isNotEmpty(), true)
    role(PASSWORD, password.isNotEmpty(), true)
    role(NOTES, notes.isNotEmpty(), true)
    val rules = customFields.any { it.title == PasswordUrlRules.FIELD }
    // Never broaden a restrictive or unreadable URL policy to a default autofill match.
    val carryUrl = !rules || bw || local
    if (rules && carryUrl) {
        val policy = checkNotNull(PasswordUrlRules.read(customFields))
        if (policy.map { it.url }.distinct() != allWebsites) lost += URL
    }
    role(URL, website.isNotEmpty(), carryUrl)
    role(URL, websites.isNotEmpty() || rules, bw || local)
    role(TOTP, authenticatorKey.isNotEmpty(), kp || bw || local)
    role(TOTP, hasAuthenticator && authenticatorKey.isEmpty())
    role(CONTENT_EXTENSIONS, extensions().values.any { it.isNotEmpty() }, kp || local)
    role(CONTENT_EXTENSIONS, linkedApps.isNotEmpty() || barcodePayload.isNotEmpty())
    role(ATTACHMENT, attachments.isNotEmpty())
    role(PASSWORD_HISTORY, passwordHistory.isNotEmpty())
    role(SSH_KEY, sshKeyData.isNotEmpty())
    role(WIFI_METADATA, wifiMetadata.isNotEmpty())
    role(SSO_PROVIDER, ssoProvider.isNotEmpty())
    role(PASSKEY_BINDING, passkeyBindings.isNotEmpty())
    role(ICON, customIconType != VaultEntry.ICON_TYPE_NONE || customIconValue != null || customIconUpdatedAt != 0L)
    role(FAVORITE, isFavorite, kp || bw || local)
    role(SORT_ORDER, sortOrder != 0, kp || local)
    role(CATEGORY, categoryId != null || legacyCategoryId != null || category != VaultEntry("", "", "", "").category, local)
    role(ARCHIVED, isArchived || archivedAtEpochMillis != null)
    role(LINK_REFS, boundNoteId != null || legacyBoundNoteId != null || ssoRefEntryId != null || legacySsoRefEntryId != null)
    role(BOUND_RELATIONS, replicaGroupId != null || passwordGroupId != null || isGroupCover)
    role(OTHER, androidBackupMetadata != null || bitwardenItemExtras != null || bitwardenLoginExtras != null ||
        bitwardenUriExtras.isNotEmpty() || legacyAndroidId != null || bitwardenCipherType != 1 || deletedAtEpochMillis != null)
    val used = (standard + extensionNames).mapTo(hashSetOf()) { it.lowercase() }
    val fields = customFields.filter { f ->
        when {
            f.title == PasswordUrlRules.FIELD -> carryUrl
            reserved(f.title) || kp && !used.add(f.title.lowercase()) -> {
                lost += if (f.title.startsWith("monica.content.")) CONTENT_EXTENSIONS else CUSTOM_FIELD
                false
            }
            else -> {
                kept += CUSTOM_FIELD
                role(CUSTOM_FIELD, f.presetId != null || f.fieldType != VaultCustomField.FIELD_TYPE_TEXT || f.isRequired ||
                    f.placeholder.isNotEmpty() || f.androidBackupMetadata != null || f.bitwardenFieldMetadata != null || f.legacyAndroidId != null || f.sortOrder != 0)
                true
            }
        }
    }
    val mapped = copy(customFields = fields, website = website.takeIf { carryUrl }.orEmpty(),
        attachments = emptyList(), passwordHistory = emptyList())
    // Reject expressions and invalid drafts during review, before the first item in a batch is committed.
    when (format) {
        LoginFormat.KEEPASS -> mapped.keepassFields()
        LoginFormat.MDBX -> MdbxLoginPayload.encode(null, mapped.mdbxDraft())
        LoginFormat.BITWARDEN -> mapped.bitwardenDraft(null)
        LoginFormat.LOCAL -> Unit
    }
    return MappedLogin(mapped, kept, lost)
}

internal fun MappedLogin.withAssets(files: List<VaultAttachment>?, versions: List<VaultPasswordHistoryEntry>? = null): MappedLogin {
    val carried = buildSet {
        if (!files.isNullOrEmpty()) add(ATTACHMENT)
        if (!versions.isNullOrEmpty()) add(PASSWORD_HISTORY)
    }
    return MappedLogin(entry.copy(attachments = files.orEmpty(), passwordHistory = versions.orEmpty()),
        retained + carried, losses - carried)
}

internal fun VaultEntry.transferFiles(format: LoginFormat, source: LoginFormat, supportsMime: Boolean = true): List<VaultAttachment>? {
    val kp = format == LoginFormat.KEEPASS
    val bw = format == LoginFormat.BITWARDEN
    if (!kp && !bw && format != LoginFormat.MDBX) return null
    val maxSize = if (kp) MAX_ATTACHMENT_BYTES.toLong() else 32L * 1024 * 1024 - (if (bw) 80 else 0)
    return attachments.takeIf { files ->
        files.size <= MdbxAttachmentLimits.MAX_COUNT && files.distinctBy { it.id }.size == files.size &&
            files.distinctBy { it.fileName }.size == files.size && files.all { file ->
                val readable = when (source) {
                    LoginFormat.LOCAL -> file.source == VaultAttachment.SOURCE_LOCAL && file.keepassBinaryRef == null &&
                        file.downloadState == VaultAttachment.DOWNLOAD_DOWNLOADED
                    LoginFormat.KEEPASS -> file.source == VaultAttachment.SOURCE_KEEPASS && file.keepassBinaryRef != null
                    LoginFormat.MDBX -> file.source == VaultAttachment.SOURCE_MDBX && file.sha256Hex != null
                    LoginFormat.BITWARDEN -> file.source == VaultAttachment.SOURCE_BITWARDEN && file.sha256Hex != null
                }
                readable && !file.isDeleted && file.deletedAtEpochMillis == null && file.walletPhotoRole == null &&
                    file.bitwardenAttachmentId == null && file.bitwardenUrl == null && file.bitwardenFileKeyEnc == null &&
                    file.legacyAndroidId == null && file.sizeBytes in 1L..maxSize &&
                    file.fileName.isNotBlank() && file.fileName.length <= (if (kp) 4096 else if (bw) 255 else 512) && '\u0000' !in file.fileName &&
                    (supportsMime || file.mimeType == "application/octet-stream")
            } && files.sumOf { it.sizeBytes } <= MdbxAttachmentLimits.MAX_BYTES
    }
}

internal fun VaultEntry.simpleHistory() = passwordHistory.all { row ->
    row.password.isNotEmpty() && row.password.length <= 1_000_000 && !keepassExpression.containsMatchIn(row.password) &&
        row.legacyAndroidId == null && row.bitwardenLastUsedDate == null && row.bitwardenHistoryExtras == null
}

internal fun VaultEntry.keepassFields() = buildList {
    fun field(name: String, value: String, protect: Boolean = false) {
        require(!keepassExpression.containsMatchIn(value))
        add(NativeKeePassField(name, value, protect))
    }
    field("Title", title); field("UserName", username); field("Password", password, true)
    field("URL", website); field("Notes", notes)
    if (isFavorite) field("MonicaIsFavorite", "true")
    if (sortOrder != 0) field("MonicaSortOrder", sortOrder.toString())
    if (authenticatorKey.isNotEmpty()) field("otp", authenticatorKey, true)
    extensions().forEach { (k, v) -> if (v.isNotEmpty()) field(k, v, true) }
    customFields.forEach { field(it.title, it.value, it.isProtected || it.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD) }
}

internal fun NativeKeePassEntryDetail.localLogin(assets: KeePassLoginAssets? = null): MappedLogin {
    require(fields.none { it.value != it.displayValue || it.value.contains("{REF:", true) })
    require(fields.none { it.name == PasswordUrlRules.FIELD })
    val values = fields.associate { it.name to it.value }
    fun value(name: String) = values[name].orEmpty()
    val custom = fields.filterNot { it.name in standard || it.name in extensionNames || it.name in setOf("otp", "MonicaIsFavorite", "MonicaSortOrder") }
    val loss = buildSet {
        if (attachments.isNotEmpty()) add(ATTACHMENT)
        if (entry.historyCount > 0) add(PASSWORD_HISTORY)
        if (assets?.otherMetadata == true) add(OTHER)
        if (tags.isNotEmpty() || options.copy(expiryUtc = null) != NativeKeePassEntryOptions()) add(OTHER)
        if (fields.any { it.name in standard && it.protected && it.name != "Password" }) add(OTHER)
        if (value("MonicaIsFavorite") !in setOf("", "true", "false", "1", "0")) add(FAVORITE)
        if (value("MonicaSortOrder").isNotEmpty() && value("MonicaSortOrder").toIntOrNull() == null) add(SORT_ORDER)
        if (custom.any { it.name.contains("passkey", true) }) add(PASSKEY_BINDING)
        if (custom.any { it.name.contains("otp", true) }) add(TOTP)
    }
    return VaultEntry(entry.id, value("Title"), value("UserName"), value("Password"), value("URL"), value("Notes"),
        isFavorite = value("MonicaIsFavorite") in setOf("1", "true"), sortOrder = value("MonicaSortOrder").toIntOrNull() ?: 0,
        authenticatorKey = value("otp"), hasAuthenticator = value("otp").isNotEmpty(),
        appPackageName = value("App Package Name"), appName = value("App Name"), email = value("Email"), phone = value("Phone"),
        addressLine = value("Address"), city = value("City"), state = value("State"), zipCode = value("Postal Code"), country = value("Country"),
        creditCardNumber = value("Card Number"), creditCardHolder = value("Card Holder"), creditCardExpiry = value("Card Expiry"), creditCardCVV = value("Card CVV"),
        customFields = custom.map { VaultCustomField("", it.name, it.value, it.protected) }).mapLogin(LoginFormat.LOCAL, loss)
        .withAssets(assets?.files, assets?.history)
}

internal fun VaultEntry.mdbxDraft() = MdbxLoginDraft(title, username, password, website, notes,
    customFields.mapIndexed { i, f -> MdbxLoginField(i, f.title, f.value, f.isProtected || f.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD) })

internal fun MdbxDetail.localLogin(): MappedLogin {
    val draft = MdbxLoginPayload.decode(this)
    val versions = MdbxLoginPayload.history(this)
    val files = attachments.takeIf { values -> values.size <= MdbxAttachmentLimits.MAX_COUNT &&
        values.distinctBy { it.id }.size == values.size && values.all {
            it.entryId == item.id && it.folderId == item.folderId && it.size in 1L..(32L * 1024 * 1024) && it.name.isNotBlank()
        }
    }?.map { file -> VaultAttachment(file.id, VaultAttachment.SOURCE_MDBX, file.name, file.mimeType ?: "application/octet-stream",
        file.size, file.sha256, createdAtEpochMillis = 0, updatedAtEpochMillis = 0) }
    val loss = buildSet {
        if (attachments.isNotEmpty()) add(ATTACHMENT)
        if (versions == null) add(PASSWORD_HISTORY)
        if (MdbxLoginPayload.groupId(this@localLogin) != null || MdbxLoginPayload.boundNote(this@localLogin) != null) add(LINK_REFS)
        val original = kotlinx.serialization.json.Json.parseToJsonElement(payload)
        if (kotlinx.serialization.json.Json.parseToJsonElement(MdbxLoginPayload.encode(null, draft, versions.orEmpty())) != original) add(OTHER)
    }
    return VaultEntry(item.id, draft.title, draft.username, draft.password, draft.website, draft.notes, item.favorite,
        customFields = draft.fields.map { VaultCustomField("", it.title, it.value, it.protected) }).mapLogin(LoginFormat.LOCAL, loss).withAssets(files, versions)
}

internal fun VaultEntry.bitwardenDraft(folder: String?) = BitwardenVaultCipherDraft(name = title, notes = notes,
    passwordHistory = passwordHistory.takeIf { it.isNotEmpty() }?.map { version ->
        BitwardenLoginVersion(version.password, version.bitwardenLastUsedDate ?: java.time.Instant.ofEpochMilli(version.lastUsedAtEpochMillis).toString())
    },
    folderId = folder, favorite = isFavorite, values = mapOf("username" to username, "password" to password, "totp" to authenticatorKey),
    uris = PasswordUrlRules.read(customFields)?.map { BitwardenVaultUri(it.url, it.mode.match) } ?: allWebsites.map { BitwardenVaultUri(it) },
    customFields = customFields.filterNot { it.title == PasswordUrlRules.FIELD }.map {
        BitwardenVaultCustomField(it.title, it.value, if (it.isProtected || it.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD) 1 else 0)
    })

internal fun BitwardenVaultCipher.localLogin(): MappedLogin {
    require(editable && organizationId == null && reprompt == 0 && deletedDate == null && type == 1 && nativePasskeyCount == 0)
    val versions = passwordHistory?.map { version ->
        val time = java.time.Instant.parse(version.lastUsedDate)
        VaultPasswordHistoryEntry("", version.password, time.toEpochMilli(),
            bitwardenLastUsedDate = version.lastUsedDate.takeIf { time.nano % 1_000_000 != 0 })
    }
    val fields = customFields.filter { it.type in 0..1 && it.linkedId == null }.map { VaultCustomField("", it.name, it.value, it.type == 1) }.toMutableList()
    require(fields.none { it.title == PasswordUrlRules.FIELD })
    if (uris.isNotEmpty()) fields += VaultCustomField("", PasswordUrlRules.FIELD, PasswordUrlRules.encode(uris.map { uri ->
        PasswordUrlRules.Rule(uri.uri, PasswordUrlRules.Mode.entries.single { it.match == uri.match })
    }))
    val loss = buildSet {
        if (attachments.isNotEmpty()) add(ATTACHMENT)
        if (versions == null) add(PASSWORD_HISTORY)
        if (opaqueTransferMetadata || revisionDate.isBlank()) add(OTHER)
        if (customFields.any { it.type !in 0..1 || it.linkedId != null }) add(CUSTOM_FIELD)
        if (values.keys.any { it !in setOf("username", "password", "totp") }) add(OTHER)
    }
    return VaultEntry(id, name, values["username"].orEmpty(), values["password"].orEmpty(), uris.firstOrNull()?.uri.orEmpty(), notes,
        favorite, websites = uris.drop(1).map { it.uri }, customFields = fields, hasAuthenticator = !values["totp"].isNullOrEmpty(),
        authenticatorKey = values["totp"].orEmpty()).mapLogin(LoginFormat.LOCAL, loss).withAssets(null, versions)
}
