package com.monicapass.kmp.mdbx

import uniffi.mdbx_ffi.*
import java.util.UUID

class NativeMdbxTokenMetadata(val labelId: String?, val assignmentId: String?, val payload: String?, favorites: List<String>) {
    val favorites = favorites.toList()
    val favorite get() = favorites.isNotEmpty()
    override fun toString() = "NativeMdbxTokenMetadata(<redacted>)"
}

/** Same labels as Android; disclose one token's fields only after its native authorization. */
object NativeMdbxTokenMetadataStore {
    const val FIELDS = "monica:api-token:fields:v1"
    const val FAVORITE = "monica:api-token:favorite:v1"
    /** Presentation only. Never disclose label payloads while building a collection. */
    internal fun favoriteAssignments(vault: MdbxVault, id: String, collection: String): List<String> {
        val favorites = mutableListOf<String>()
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        var count = 0
        do {
            val page = vault.listObjectLabelAssignmentSummariesByObject(id, 100u, cursor)
            count += page.items.size
            if (count > 4096) throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
            for (assignment in page.items.filterNot { it.deleted }) {
                if (assignment.objectId != id) throw NativeMdbxException(NativeMdbxFailure.CHANGED)
                val label = vault.getObjectLabelSummary(assignment.labelId) ?: continue
                if (label.deleted || label.name != FAVORITE) continue
                if (label.collectionId != collection || label.payloadSchemaVersion != 1u)
                    throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
                favorites += assignment.assignmentId
            }
            cursor = page.nextCursor
            if (cursor != null && (page.items.isEmpty() || !seen.add(cursor))) throw NativeMdbxException(NativeMdbxFailure.CHANGED)
        } while (cursor != null)
        return favorites.toList()
    }

    internal fun favoriteCommands(id: String, collection: String, previous: List<String>, favorite: Boolean): List<MdbxWriteCommand> = buildList {
        if (!favorite) previous.forEach { add(MdbxWriteCommand.RemoveObjectLabelAssignment(it)) }
        else if (previous.isEmpty()) {
            val label = UUID.randomUUID().toString()
            add(MdbxWriteCommand.CreateObjectLabel(label, collection, FAVORITE, "{\"kind\":\"monica-api-token-favorites\"}", 1u))
            add(MdbxWriteCommand.AssignObjectLabel(UUID.randomUUID().toString(), id, label))
        }
    }
    internal fun read(vault: MdbxVault, id: String, collection: String, device: MdbxDeviceContext): NativeMdbxTokenMetadata {
        val favorites = mutableListOf<String>()
        var fields: Triple<String, String, String>? = null
        var cursor: String? = null
        val cursors = mutableSetOf<String>()
        var count = 0
        do {
            val page = vault.listObjectLabelAssignmentSummariesByObject(id, 100u, cursor)
            count += page.items.size
            if (count > 4096) throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
            for (assignment in page.items.filterNot { it.deleted }) {
                if (assignment.objectId != id) throw NativeMdbxException(NativeMdbxFailure.CHANGED)
                val summary = vault.getObjectLabelSummary(assignment.labelId) ?: continue
                if (summary.deleted || summary.name !in setOf(FIELDS, FAVORITE)) continue
                if (summary.collectionId != collection || summary.payloadSchemaVersion != 1u)
                    throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
                if (summary.name == FAVORITE) favorites += assignment.assignmentId
                else {
                    if (fields != null) throw NativeMdbxException(NativeMdbxFailure.UNSUPPORTED)
                    val disclosure = vault.revealObjectLabelWithDeviceContextAndLimits(summary.labelId, device,
                        MdbxObjectMetadataDisclosureLimits(64uL * 1024uL))
                    val authorization = disclosure.projectAuthorization.decision
                    if (authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                        authorization.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE })
                        throw NativeMdbxException(NativeMdbxFailure.POLICY)
                    val label = disclosure.label ?: throw NativeMdbxException(NativeMdbxFailure.POLICY)
                    if (label.labelId != summary.labelId || label.name != FIELDS || label.collectionId != collection)
                        throw NativeMdbxException(NativeMdbxFailure.CHANGED)
                    fields = Triple(label.labelId, assignment.assignmentId, label.payloadJson)
                }
            }
            cursor = page.nextCursor
            if (cursor != null && (page.items.isEmpty() || !cursors.add(cursor))) throw NativeMdbxException(NativeMdbxFailure.CHANGED)
        } while (cursor != null)
        return NativeMdbxTokenMetadata(fields?.first, fields?.second, fields?.third, favorites)
    }

    fun commands(id: String, collection: String, previous: NativeMdbxTokenMetadata?, payload: String, favorite: Boolean): List<MdbxWriteCommand> = buildList {
        if (previous?.payload != payload && (previous?.payload != null || payload != "{\"schema\":\"monica.api-token.fields.v1\"}")) {
            if (previous?.labelId != null) add(MdbxWriteCommand.UpdateObjectLabel(previous.labelId, FIELDS, payload, 1u))
            else {
                val label = UUID.randomUUID().toString()
                add(MdbxWriteCommand.CreateObjectLabel(label, collection, FIELDS, payload, 1u))
                add(MdbxWriteCommand.AssignObjectLabel(UUID.randomUUID().toString(), id, label))
            }
        }
        if (!favorite) previous?.favorites.orEmpty().forEach { add(MdbxWriteCommand.RemoveObjectLabelAssignment(it)) }
        else if (previous?.favorite != true) {
            val label = UUID.randomUUID().toString()
            add(MdbxWriteCommand.CreateObjectLabel(label, collection, FAVORITE, "{\"kind\":\"monica-api-token-favorites\"}", 1u))
            add(MdbxWriteCommand.AssignObjectLabel(UUID.randomUUID().toString(), id, label))
        }
    }
}
