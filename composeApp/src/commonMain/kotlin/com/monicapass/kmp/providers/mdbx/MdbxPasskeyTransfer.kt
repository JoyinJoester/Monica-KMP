package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.providers.StrictVaultJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Persisted inside the authenticated local vault. The original is a recovery copy until explicit acknowledgment. */
@Serializable
internal data class MdbxPasskeyIntent(val targetId: String, val location: String, val identity: String,
    val frontier: String, val folder: String, val original: VaultPasskey, val move: Boolean, val complete: Boolean = false) {
    override fun toString() = "MdbxPasskeyIntent(<redacted>)"
}
internal fun VaultPasskey.independentlyPortable() = boundPasswordId == null && legacyBoundPasswordId == null &&
    legacyAndroidId == null && legacyCategoryId == null && categoryId == null && !isFavorite && androidBackupMetadata == null &&
    mdbxDatabaseId == null && mdbxFolderId == null && keepassDatabaseId == null && keepassGroupPath == null &&
    bitwardenVaultId == null && bitwardenCipherId == null && bitwardenFolderId == null && syncStatus == "NONE" &&
    isBackupEligible && publicKeyAlgorithm in VaultPasskey.SOFTWARE_ALGORITHMS && signCount == 0L && software &&
    mdbxMetadata == null && mdbxEntryId == null &&
    privateKeyReference.isBlank() && !privateKeyPkcs8.isNullOrBlank()
internal expect fun portableMdbxKeyPair(record: VaultPasskey): Pair<String, String>
internal expect fun importMdbxKeyPair(record: VaultPasskey, privateValue: String): VaultPasskey
internal fun MdbxPasskeyIntent.payload(): String {
    val r = original
    require(r.independentlyPortable())
    normalizeCredential(r.credentialId)
    val (publicKey, privateKey) = portableMdbxKeyPair(r)
    return buildJsonObject {
        put("kind", "passkey"); put("credential_id", r.credentialId); put("rp_id", r.rpId); put("rp_name", r.rpName)
        put("user_id", r.userId); put("user_name", r.userName); put("user_display_name", r.userDisplayName)
        put("public_key_algorithm", r.publicKeyAlgorithm); put("public_key", publicKey); put("private_key_alias", privateKey)
        put("transports", r.transports.joinToString(",")); put("aaguid", r.aaguid); put("sign_count", r.signCount)
        put("backup_eligible", r.isBackupEligible); put("backup_state", r.isBackedUp)
        r.fido2Extensions?.let { put("fido2_extensions", it) }
        put("notes", r.notes); put("passkey_mode", "LEGACY"); put("key_status", "portable")
        put("created_at", r.createdAtEpochMillis); put("last_used_at", r.lastUsedAtEpochMillis); put("use_count", r.useCount)
        put("is_discoverable", r.isDiscoverable); put("is_user_verification_required", r.isUserVerificationRequired)
        put("icon_url", r.iconUrl?.let(::JsonPrimitive) ?: JsonNull); put("bound_password_entry_id", JsonNull)
    }.toString()
}
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal fun normalizeCredential(id: String): String {
    require(id.length in 1..2048)
    val normalized = id.replace('+', '-').replace('/', '_')
    val bare = normalized.trimEnd('=')
    val padded = bare.padEnd((bare.length + 3) / 4 * 4, '=')
    require(bare.isNotEmpty() && (normalized == bare || normalized == padded))
    val bytes = kotlin.io.encoding.Base64.UrlSafe.decode(padded)
    return try {
        require(kotlin.io.encoding.Base64.UrlSafe.encode(bytes) == padded)
        bare
    } finally { bytes.fill(0) }
}
/** A newer or unreadable binding cannot prove independence. Only Android's documented string fields are recognized. */
internal fun hasNoMdbxKeyBinding(raw: String, credential: String): Boolean {
    if (raw.isBlank()) return true
    val fields = setOf("credentialId", "rpId", "rpName", "userName", "userDisplayName")
    return runCatching {
        StrictVaultJson.parseArray(raw, 256 * 1024).all { value ->
            val row = value.jsonObject
            val id = row["credentialId"]?.jsonPrimitive?.takeIf { it.isString }?.content
            !id.isNullOrBlank() && row.keys.all { it in fields } && row.values.all { it is JsonPrimitive && it.isString } &&
                normalizeCredential(id) != normalizeCredential(credential)
        }
    }.getOrDefault(false)
}
internal suspend fun verifyMdbxPasskeyTarget(session: MdbxWorkspaceSession, revision: MdbxRevision, plan: MdbxPasskeyIntent,
    expectedPayload: String, active: () -> Unit): Boolean {
    var seenTarget = false; var seenFolder = false; var count = 0; val seen = mutableSetOf<String>()
    val folderIds = mutableSetOf<String>()
    for (deleted in listOf(false, true)) {
        var cursor: String? = null; val pages = mutableSetOf<String>()
        do {
            active(); val folders = session.folders(cursor, revision, deleted); active()
            for (folder in folders.items) {
                require(folderIds.size < 4096 && folderIds.add(folder.id))
                if (folder.id == plan.folder && !folder.deleted) seenFolder = true
                for (trash in if (deleted) listOf(true) else listOf(false, true)) {
                    var next: String? = null; val cursors = mutableSetOf<String>()
                    do {
                        val objects = session.items(folder.id, revision, next, trash); active()
                        count += objects.items.size; require(count <= 32_768)
                        for (item in objects.items) {
                            if (item.type != "passkey" && item.id != plan.targetId) continue
                            require(item.type == "passkey" && item.knownSchema() && !folder.deleted && !item.deleted && seen.add(item.id))
                            val detail = session.reveal(item.id, revision); active()
                            val values = StrictVaultJson.parseObject(detail.payload, 1024 * 1024)
                            val credential = (values["credential_id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                            require(!credential.isNullOrBlank() && ("schema" !in values))
                            if (item.id == plan.targetId) {
                                require(item.folderId == plan.folder && item.title == plan.original.displayTitle() &&
                                    detail.attachments.isEmpty() && values == StrictVaultJson.parseObject(expectedPayload))
                                seenTarget = true
                            } else require(normalizeCredential(credential) != normalizeCredential(plan.original.credentialId))
                        }
                        next = objects.cursor
                        require(next == null || objects.items.isNotEmpty() && cursors.add(next))
                    } while (next != null)
                }
            }
            cursor = folders.cursor
            require(cursor == null || folders.items.isNotEmpty() && pages.add(cursor))
        } while (cursor != null)
    }
    require(seenFolder)
    return seenTarget
}
