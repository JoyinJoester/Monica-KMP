package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

enum class VaultReviewChange { ADD, CONFLICT, DELETE }
enum class VaultReviewField { ACCOUNT, WEBSITE, NOTES, FIELDS, HISTORY, ATTACHMENTS, OTHER }
data class VaultReviewRow(val key: String, val title: String, val change: VaultReviewChange, val fields: List<VaultReviewField> = emptyList())
data class VaultSyncReview(val generation: Long, val revision: Long, val digest: String,
    val rows: List<VaultReviewRow>, val retained: Int)
data class VaultDedupRow(val key: String, val title: String, val keeperKey: String, val keeperTitle: String)
data class VaultDedupReview(val generation: Long, val revision: Long, val rows: List<VaultDedupRow>, val retained: Int)
@Serializable
data class VaultMaintenanceRecovery(val id: String, val operation: String, val createdAt: Long,
    val digest: String, val after: Map<String, String>, val restored: Set<String> = emptySet())
data class VaultRecoveryRow(val key: String, val title: String, val available: Boolean)
data class VaultRecoveryReview(val generation: Long, val revision: Long, val recoveryId: String, val rows: List<VaultRecoveryRow>)

/** Full records are private to the vault worker. UI plans contain titles and opaque identities only. */
internal data class MaintenanceRecord(val key: String, val title: String, val deleted: Boolean,
    val value: JsonObject, val attachments: List<VaultAttachment>, val supported: Boolean) {
    override fun toString() = "MaintenanceRecord(<redacted>)"
}

internal val maintenanceJson = Json { encodeDefaults = true; ignoreUnknownKeys = false }

internal fun maintenanceRecords(entries: List<VaultEntry>, items: List<VaultSecureItem>, categories: List<VaultCategory>,
    passkeys: List<VaultPasskey>, drafts: Set<String>): Map<String, MaintenanceRecord> {
    val bound = passkeys.mapNotNull { it.boundPasswordId }.toSet()
    fun attachmentsSupported(values: List<VaultAttachment>) = values.all { it.source == VaultAttachment.SOURCE_LOCAL }
    val result = linkedMapOf<String, MaintenanceRecord>()
    entries.forEach { e ->
        val supported = e.keepassDatabaseId == null && e.bitwardenVaultId == null && e.mdbxDatabaseId == null &&
            e.keepassEntryUuid == null && e.keepassGroupUuid == null && e.keepassGroupPath == null &&
            e.bitwardenCipherId == null && e.bitwardenFolderId == null && e.bitwardenRevisionDate == null && !e.bitwardenLocalModified &&
            e.mdbxFolderId == null && e.legacyBoundNoteId == null && e.legacySsoRefEntryId == null && e.passkeyBindings.isBlank() && e.id !in bound &&
            e.passwordGroupId == null && e.replicaGroupId == null && !e.isGroupCover &&
            e.androidBackupMetadata == null && e.customFields.none { it.androidBackupMetadata != null || it.title.startsWith("monica.") || it.title.startsWith("__") } && attachmentsSupported(e.attachments)
        result["password:${e.id}"] = MaintenanceRecord("password:${e.id}", e.title, e.isDeleted,
            maintenanceJson.encodeToJsonElement(e).jsonObject, e.attachments, supported)
    }
    items.forEach { e ->
        val supported = e.keepassDatabaseId == null && e.bitwardenVaultId == null && e.mdbxDatabaseId == null &&
            e.keepassEntryUuid == null && e.keepassGroupUuid == null && e.keepassGroupPath == null &&
            e.bitwardenCipherId == null && e.bitwardenFolderId == null && e.bitwardenRevisionDate == null && !e.bitwardenLocalModified &&
            e.mdbxFolderId == null && e.replicaGroupId == null && e.authenticator?.legacyBoundPasswordId == null && e.androidBackupMetadata == null &&
            e.id !in drafts && attachmentsSupported(e.attachments) &&
            e.imageReferences.all { reference -> e.attachments.any { it.id == reference || it.localPath == reference } }
        result["item:${e.id}"] = MaintenanceRecord("item:${e.id}", e.title, e.isDeleted,
            maintenanceJson.encodeToJsonElement(e).jsonObject, e.attachments, supported)
    }
    categories.forEach { e ->
        result["category:${e.id}"] = MaintenanceRecord("category:${e.id}", e.name, false,
            maintenanceJson.encodeToJsonElement(e).jsonObject, emptyList(),
            e.bitwardenVaultId == null && e.mdbxDatabaseId == null && e.bitwardenFolderId == null && e.syncItemTypes.isEmpty())
    }
    require(result.size == entries.size + items.size + categories.size) { "Duplicate maintenance identities" }
    return result
}

internal fun syncReview(local: Map<String, MaintenanceRecord>, remote: Map<String, MaintenanceRecord>,
    generation: Long, revision: Long, digest: String): VaultSyncReview {
    val rows = remote.values.filter { it.supported && local[it.key]?.supported != false && local[it.key]?.let(::syncComparable) != syncComparable(it) }
        .filter { !it.deleted || it.key in local }
        .map { record ->
            val before = local[record.key]?.let(::syncComparable)
            val after = syncComparable(record)
            val changed = record.value.keys.filter { before?.get(it) != after[it] }.map { field -> when (field) {
                "username", "password", "email", "phone" -> VaultReviewField.ACCOUNT
                "website", "websites", "linkedApps", "appPackageName" -> VaultReviewField.WEBSITE
                "notes", "note" -> VaultReviewField.NOTES
                "customFields" -> VaultReviewField.FIELDS
                "passwordHistory" -> VaultReviewField.HISTORY
                "attachments", "imageReferences" -> VaultReviewField.ATTACHMENTS
                else -> VaultReviewField.OTHER
            } }.distinct()
            VaultReviewRow(record.key, record.title, if (record.deleted) VaultReviewChange.DELETE else if (record.key in local) VaultReviewChange.CONFLICT else VaultReviewChange.ADD, changed)
        }
    return VaultSyncReview(generation, revision, digest, rows,
        remote.values.count { !it.supported || local[it.key]?.supported == false })
}

/** Paths are device-local hints, never content differences or portable references. */
private fun syncComparable(record: MaintenanceRecord): JsonObject {
    val values = record.value.toMutableMap()
    (values["attachments"] as? JsonArray)?.let { attachments -> values["attachments"] = JsonArray(attachments.map {
        JsonObject(it.jsonObject + ("localPath" to JsonNull))
    }) }
    (values["imageReferences"] as? JsonArray)?.let { references -> values["imageReferences"] = JsonArray(references.map { reference ->
        val value = reference.jsonPrimitive.content
        JsonPrimitive(record.attachments.firstOrNull { it.localPath == value }?.id ?: value)
    }) }
    return JsonObject(values)
}

/** Conservative full-project inclusion: lists are multisets, scalar/structured data must be identical.
 * Only non-content identity/order/timestamps differ. Unknown blocks and relationships are retained. */
internal fun dedupReview(entries: List<VaultEntry>, records: Map<String, MaintenanceRecord>,
    generation: Long, revision: Long): VaultDedupReview {
    val referenced = entries.mapNotNull { it.ssoRefEntryId }.toSet() + records.values.mapNotNull {
        ((it.value["authenticator"] as? JsonObject)?.get("boundPasswordId") as? JsonPrimitive)?.contentOrNull
    }
    val eligible = entries.filter { e -> records.getValue("password:${e.id}").supported && !e.isDeleted &&
        e.id !in referenced && e.boundNoteId == null && e.legacyBoundNoteId == null && e.ssoRefEntryId == null &&
        e.legacySsoRefEntryId == null && e.passwordGroupId == null && e.replicaGroupId == null && !e.isGroupCover &&
        !e.hasAuthenticator && e.authenticatorKey.isBlank() && e.loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
        e.customFields.none { it.title.startsWith("__monica_") || it.title.startsWith("monica.") ||
            it.fieldType !in setOf("TEXT", "PASSWORD", "NUMBER", "DATE", "URL", "EMAIL", "PHONE") } }
    val ignored = setOf("id", "createdAtEpochMillis", "updatedAtEpochMillis", "sortOrder")
    val content = eligible.associate { e -> e.id to JsonObject(records.getValue("password:${e.id}").value.filterKeys { it !in ignored }) }
    fun covers(keeper: JsonObject, candidate: JsonObject): Boolean = candidate.all { (key, value) ->
        val have = keeper[key]
        if (value is JsonArray && have is JsonArray) {
            val remaining = have.toMutableList()
            value.all { item -> remaining.remove(item) }
        } else have == value
    }
    // Select maximal survivors first, then prove each removal against ONE final survivor.
    var retained = entries.size - eligible.size
    val rows = mutableListOf<VaultDedupRow>()
    // Partition by all scalar/structured attributes, collapse identical list variants, and bound
    // comparisons for an adversarial family of mutually incomparable projects.
    val groups = eligible.groupBy { e -> JsonObject(content.getValue(e.id).filterValues { it !is JsonArray }) }
    for (group in groups.values) {
        val variants = group.groupBy { content.getValue(it.id) }
        if (variants.size > 256) { retained += group.size; continue }
        val ordered = variants.values.map { equal -> equal.minBy { it.id } }.sortedWith(
            compareByDescending<VaultEntry> { content.getValue(it.id).values.filterIsInstance<JsonArray>().sumOf { a -> a.size } }.thenBy { it.id })
        val survivors = mutableListOf<VaultEntry>()
        for (candidate in ordered) if (survivors.none { covers(content.getValue(it.id), content.getValue(candidate.id)) }) survivors += candidate
        for (e in group) if (survivors.none { it.id == e.id }) {
            survivors.firstOrNull { covers(content.getValue(it.id), content.getValue(e.id)) }?.let { keeper ->
                rows += VaultDedupRow("password:${e.id}", e.title, "password:${keeper.id}", keeper.title)
            }
        }
    }
    return VaultDedupReview(generation, revision, rows, retained)
}

internal fun validateMaintenanceReferences(records: Map<String, MaintenanceRecord>) {
    fun reference(record: MaintenanceRecord, field: String, prefix: String) {
        val id = (record.value[field] as? JsonPrimitive)?.contentOrNull ?: return
        require("$prefix:$id" in records) { "Incomplete project reference" }
    }
    records.values.forEach { record ->
        reference(record, "categoryId", "category")
        if (record.key.startsWith("password:")) {
            reference(record, "boundNoteId", "item")
            reference(record, "ssoRefEntryId", "password")
        }
        ((record.value["authenticator"] as? JsonObject)?.get("boundPasswordId") as? JsonPrimitive)?.contentOrNull?.let {
            require("password:$it" in records) { "Incomplete authenticator binding" }
        }
    }
}
