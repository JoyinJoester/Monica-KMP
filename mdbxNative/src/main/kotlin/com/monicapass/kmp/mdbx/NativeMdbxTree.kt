package com.monicapass.kmp.mdbx

import java.security.MessageDigest
import kotlinx.serialization.json.*
import uniffi.mdbx_ffi.*

/** An active subtree fits in one native commit at the destination and one reversible commit at the source.
 * Preserve object, folder, label and attachment identities across distinct vault IDs; collisions are refused. */
data class NativeTreeInfo(val digest: String, val policy: String, val folders: Int, val items: Int, val files: Int, val bytes: Long)

internal class NativeTreeImage(val info: NativeTreeInfo, val commands: List<MdbxWriteCommand>,
    val uploads: List<MdbxAttachmentBatchCommand.Create>, val tombstones: List<MdbxWriteCommand>, val attachmentTombstones: List<MdbxAttachmentBatchCommand.Delete>, val credentials: Map<String, String>) {
    fun clear() { uploads.forEach { it.content.fill(0) } }
}
internal object NativeMdbxTree {
    private fun unsupported(): Nothing = throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
    private fun deny(): Nothing = throw NativeMdbxException(NativeMdbxFailure.POLICY)
    private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun policy(v: MdbxVault): String = hash(v.resolveTigaPolicy(MdbxTigaScope(MdbxTigaScopeType.VAULT, null)).toString().encodeToByteArray())
    private fun allow(v: MdbxVault, device: MdbxDeviceContext, scope: MdbxTigaScope, op: MdbxTigaOperation) {
        val decision = v.authorizeTigaOperation(scope, op, device)
        if (decision.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
            decision.constraints.any { op != MdbxTigaOperation.DECRYPT_ATTACHMENT ||
                it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) deny()
    }
    private fun <T> pages(load: (String?) -> Pair<List<T>, String?>, limit: Int): List<T> {
        val rows = mutableListOf<T>(); val seen = mutableSetOf<String>(); var next: String? = null
        do {
            val (part, cursor) = load(next); rows += part; next = cursor
            if (rows.size > limit || next != null && (part.isEmpty() || !seen.add(next))) unsupported()
        } while (next != null)
        return rows
    }
    fun noOtherCredentials(v: MdbxVault, device: MdbxDeviceContext, moving: Map<String,String>,
        parse: ((String,Boolean) -> String)?, ignoreOwn: Boolean) {
        if (moving.isEmpty()) return
        val inspect = parse ?: unsupported()
        var scanned = 0; val seenFolders = mutableSetOf<String>(); val seenKeys = mutableSetOf<String>()
        for (trash in listOf(false, true)) {
            val dirs = pages({ cursor -> (if (trash) v.listDeletedCollectionSummaries(100u, cursor)
                else v.listCollectionSummaries(100u, cursor)).run { items to nextCursor } }, 4096)
            for (dir in dirs) {
                if (!seenFolders.add(dir.collectionId)) unsupported()
                for (deleted in if (trash) listOf(true, false) else listOf(false, true)) {
                    val rows = pages({ cursor -> (if (deleted) v.listDeletedObjectSummaries(dir.collectionId, "passkey", 100u, cursor)
                        else v.listObjectSummaries(dir.collectionId, "passkey", 100u, cursor)).run { items to nextCursor } }, 4096)
                    for (row in rows) {
                        if (++scanned > 8192 || row.objectTypeId != "passkey" || row.payloadSchemaVersion != 1u || !seenKeys.add(row.objectId)) unsupported()
                        if (ignoreOwn && !trash && !deleted && row.objectId in moving) continue
                        val result = v.revealObjectWithDeviceContextAndLimits(row.objectId, device, MdbxObjectDisclosureLimits(1024uL * 1024uL))
                        if (result.authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                            result.authorization.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) deny()
                        val other = result.`object` ?: deny()
                        if (other.objectId != row.objectId || other.collectionId != dir.collectionId || other.objectTypeId != "passkey" ||
                            inspect(other.payloadJson, false) in moving.values) unsupported()
                    }
                }
            }
        }
    }
    fun capture(v: MdbxVault, device: MdbxDeviceContext, root: String, includeBytes: Boolean,
        moving: Boolean, credential: ((String, Boolean) -> String)?): NativeTreeImage {
        val byId = pages({ v.listCollectionSummaries(100u, it).run { items to nextCursor } }, 4096).associateBy { it.collectionId }
        val dirs = mutableListOf(byId[root] ?: unsupported()); val seen = mutableSetOf(root)
        var i = 0
        while (i < dirs.size) {
            byId.values.filter { it.groupId == dirs[i].collectionId }.sortedBy { it.collectionId }.forEach {
                if (!seen.add(it.collectionId) || dirs.size >= 128) unsupported()
                dirs += it
            }
            i++
        }
        val allEntries = mutableListOf<MdbxObjectSummary>(); val commands = mutableListOf<MdbxWriteCommand>()
        val remove = mutableListOf<MdbxWriteCommand>(); val uploads = mutableListOf<MdbxAttachmentBatchCommand.Create>()
        val attachmentTombstones = mutableListOf<MdbxAttachmentBatchCommand.Delete>()
        val credentials = mutableMapOf<String, String>()
        val facts = mutableListOf<String>(); val rootPolicy = v.resolveTigaPolicy(MdbxTigaScope(MdbxTigaScopeType.VAULT, null))
        var fileCount = 0; var total = 0L; var payloadBytes = 0L
        fun fact(vararg fields: String?) { facts += JsonArray(fields.map { it?.let(::JsonPrimitive) ?: JsonNull }).toString() }
        fun checkPolicy(scope: MdbxTigaScope) { if (v.resolveTigaPolicy(scope) != rootPolicy) deny() }
        try {
            for (dir in dirs) {
                val id = dir.collectionId; val scope = MdbxTigaScope(MdbxTigaScopeType.PROJECT, id)
                checkPolicy(scope); allow(v, device, scope, MdbxTigaOperation.EXPORT_DATA)
                if (dir.deleted || dir.favorite || dir.archived || dir.iconRef != null || v.getCollectionProfile(id) != null ||
                    v.listAttachments(id, null).any { it.entryId == null && !it.deleted }) unsupported()
                val parent = dir.groupId.takeUnless { id == root }
                commands += MdbxWriteCommand.CreateProjectWithParent(id, dir.title, parent)
                fact("folder", id, dir.title, parent)
                val entries = pages({ v.listObjectSummaries(id, null, 100u, it).run { items to nextCursor } }, 128)
                if (allEntries.size + entries.size + dirs.size > 128 || v.listDeletedObjectSummaries(id, null, 1u, null).items.isNotEmpty()) unsupported()
                allEntries += entries.sortedBy { it.objectId }
                for (label in v.listObjectLabels(id).filterNot { it.deleted }.sortedBy { it.labelId }) {
                    if (label.collectionId != id || label.payloadSchemaVersion != 1u) unsupported()
                    val record = v.revealObjectLabel(label.labelId).label ?: deny()
                    commands += MdbxWriteCommand.CreateObjectLabel(record.labelId, id, record.name, record.payloadJson, record.payloadSchemaVersion)
                    fact("label", id, record.labelId, record.name, record.payloadJson); payloadBytes += record.payloadJson.length
                }
            }
            // A tombstoned nested folder is still recoverable at its original source. Do not imply it was transferred.
            val deletedFolders = pages({ v.listDeletedCollectionSummaries(100u, it).run { items to nextCursor } }, 4096)
            if (deletedFolders.any { it.groupId in seen }) unsupported()
            val inside = allEntries.associate { it.objectId to it.objectTypeId }
            if (inside.size != allEntries.size) unsupported()
            if (moving) {
                // An outside opaque item might refer to the subtree. Plain independent logins can be proved harmless without copying them.
                var outside = 0
                val simple = setOf("kind","username","password","password_plain","passwordPlain","monica_password_encoding","title","website","notes","email","phone")
                for (dir in byId.values.filterNot { it.collectionId in seen } + deletedFolders) {
                    if (v.listDeletedObjectSummaries(dir.collectionId,null,1u,null).items.isNotEmpty()) unsupported()
                    val rows = pages({ v.listObjectSummaries(dir.collectionId,null,100u,it).run { items to nextCursor } }, 4096)
                    for (row in rows) {
                        if (++outside > 4096 || row.objectTypeId != "login" || row.payloadSchemaVersion != 1u || row.deleted) unsupported()
                        val result = v.revealObjectWithDeviceContextAndLimits(row.objectId,device,MdbxObjectDisclosureLimits(1024uL * 1024uL))
                        if (result.authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW,MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                            result.authorization.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) deny()
                        val record = result.`object` ?: deny()
                        if (record.objectId != row.objectId || record.collectionId != dir.collectionId || record.objectTypeId != "login") unsupported()
                        val body = Json.parseToJsonElement(record.payloadJson).jsonObject
                        if (body.keys.any { it !in simple } || body.values.any { it !is JsonPrimitive } ||
                            body["kind"] !in setOf(null, JsonPrimitive("password"))) unsupported()
                    }
                }
            }
            val known = setOf("login", "note", "totp", "card", "document-ref", "billing-address", "payment-account", "steam-mafile", "api-token", "passkey")
            for (entry in allEntries) {
                val id = entry.objectId; val folder = entry.collectionId; val scope = MdbxTigaScope(MdbxTigaScopeType.ENTRY, id)
                checkPolicy(scope); allow(v, device, scope, MdbxTigaOperation.EXPORT_DATA)
                if (entry.deleted || entry.payloadSchemaVersion != 1u || entry.objectTypeId !in known ||
                    v.listObjectRelationSummariesFrom(id, null, 1u, null).items.isNotEmpty() ||
                    v.listObjectRelationSummariesTo(id, null, 1u, null).items.isNotEmpty()) unsupported()
                val disclosure = v.revealObjectWithDeviceContextAndLimits(id, device, MdbxObjectDisclosureLimits(1024uL * 1024uL))
                val record = disclosure.`object` ?: deny()
                if (disclosure.authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                    disclosure.authorization.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) deny()
                if (record.collectionId != folder || record.objectId != id || record.objectTypeId != entry.objectTypeId ||
                    record.title != entry.title || record.payloadSchemaVersion != 1u || record.deleted) unsupported()
                val raw = record.payloadJson; val obj = Json.parseToJsonElement(raw).jsonObject
                // Room-backed references, group joins and nested foreign-key envelopes require a mapping proof.
                // Do not silently detach or infer links when only one side of a relationship was selected.
                fun linkedId(vararg keys: String): String? {
                    val values = keys.mapNotNull(obj::get).filterNot { it == JsonNull || it == JsonPrimitive("") }.distinct()
                    if (values.size > 1) unsupported()
                    return values.singleOrNull()?.let { value -> (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: unsupported() }
                }
                linkedId("bound_note_entry_id", "boundNoteEntryId")?.let { if (entry.objectTypeId != "login" || inside[it] != "note") unsupported() }
                linkedId("bound_password_entry_id", "boundPasswordEntryId")?.let {
                    if (entry.objectTypeId !in setOf("note","totp") || inside[it] != "login") unsupported()
                }
                for (key in listOf("bound_note_room_id", "passkey_bindings", "sso_ref_entry_id", "ssoRefEntryId",
                    "boundPasswordId", "password_group_id", "passwordGroupId", "data")) {
                    val value = obj[key]
                    if (value != null && value != JsonNull && value != JsonPrimitive("") && value != JsonArray(emptyList())) unsupported()
                }
                if (entry.objectTypeId == "passkey") {
                    credentials[id] = (credential ?: unsupported())(raw, true)
                    if (credentials.values.distinct().size != credentials.size) unsupported()
                }
                if (obj["bitwarden_mode"] == JsonPrimitive(true) || obj["keepass_mode"] == JsonPrimitive(true)) unsupported()
                commands += MdbxWriteCommand.CreateEntry(id, folder, entry.objectTypeId, entry.title, raw)
                remove += MdbxWriteCommand.DeleteEntry(id, folder)
                fact("object", folder, id, entry.objectTypeId, entry.title, raw); payloadBytes += raw.length
                if (payloadBytes > 8L * 1024 * 1024) unsupported()
                val assignments = pages({ v.listObjectLabelAssignmentSummariesByObject(id, 100u, it).run { items to nextCursor } }, 128)
                for (assignment in assignments.filterNot { it.deleted }) {
                    if (v.revealObjectLabel(assignment.labelId).label?.collectionId != folder) unsupported()
                    commands += MdbxWriteCommand.AssignObjectLabel(assignment.assignmentId, id, assignment.labelId)
                    fact("assignment", assignment.assignmentId, id, assignment.labelId)
                }
                val assets = pages({ v.listAttachmentSummaries(folder, id, 100u, it).run { items to nextCursor } }, 128)
                for (asset in assets) {
                    val descriptor = v.getAttachment(asset.attachmentId) ?: unsupported()
                    if (descriptor.deleted || descriptor.projectId != folder || descriptor.entryId != id) unsupported()
                    val size = descriptor.storedSize; if (size > NativeMdbxAttachmentLimits.MAX_BYTES.toULong()) unsupported()
                    total += size.toLong(); fileCount++
                    if (total > NativeMdbxAttachmentLimits.MAX_BYTES || fileCount > NativeMdbxAttachmentLimits.MAX_COMMANDS) unsupported()
                    val ascope = MdbxTigaScope(MdbxTigaScopeType.ATTACHMENT, asset.attachmentId)
                    checkPolicy(ascope); allow(v, device, ascope, MdbxTigaOperation.EXPORT_DATA)
                    allow(v, device, ascope, MdbxTigaOperation.DECRYPT_ATTACHMENT)
                    val bytes = v.readAttachmentContent(asset.attachmentId, NativeMdbxAttachmentLimits.MAX_BYTES.toULong())
                    var retained = false
                    try {
                        if (bytes.size.toULong() != size || hash(bytes) != descriptor.contentHash) unsupported()
                        attachmentTombstones += MdbxAttachmentBatchCommand.Delete(asset.attachmentId)
                        fact("asset", folder, id, asset.attachmentId, descriptor.fileName, descriptor.mediaType, size.toString(), descriptor.contentHash)
                        if (includeBytes) {
                            uploads += MdbxAttachmentBatchCommand.Create(asset.attachmentId, folder, id, descriptor.fileName, descriptor.mediaType, bytes)
                            retained = true
                        }
                    } finally { if (!retained) bytes.fill(0) }
                }
            }
            dirs.asReversed().forEach { remove += MdbxWriteCommand.DeleteProject(it.collectionId) }
            if (commands.size > 128 || remove.size > 128) unsupported()
            val info = NativeTreeInfo(hash(JsonArray(facts.sorted().map(::JsonPrimitive)).toString().encodeToByteArray()),
                policy(v), dirs.size, allEntries.size, fileCount, total)
            noOtherCredentials(v, device, credentials, credential, ignoreOwn = true)
            return NativeTreeImage(info, commands, uploads, remove, attachmentTombstones, credentials)
        } catch (e: Throwable) { uploads.forEach { it.content.fill(0) }; throw e }
    }
}
