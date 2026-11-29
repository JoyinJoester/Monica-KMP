package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.json.*

/** A group is complete only after the last folder and object page from the same native observation. */
internal suspend fun MdbxWorkspaceSession.readLoginProject(expected: MdbxRevision, group: String): List<MdbxDetail> {
    require(group.isNotBlank())
    val members = mutableListOf<MdbxDetail>(); val seenFolders = mutableSetOf<String>(); val seenRows = mutableSetOf<String>()
    val folderCursors = mutableSetOf<String>(); var next: String? = null
    do {
        val folders = folders(next, expected)
        for (folder in folders.items) {
            require(!folder.deleted && seenFolders.add(folder.id) && seenFolders.size <= 2048)
            val cursors = mutableSetOf<String>(); var cursor: String? = null
            do {
                val objects = items(folder.id, expected, cursor)
                for (item in objects.items.filter { it.type == "login" }) {
                    require(seenRows.add(item.id) && seenRows.size <= 4096 && !item.deleted)
                    val detail = reveal(item.id, expected); require(detail.item == item)
                    if (MdbxLoginPayload.groupId(detail) == group) {
                        require(members.size < 128); MdbxLoginPayload.decode(detail)
                        members += detail
                    }
                }
                cursor = objects.cursor; require(cursor == null || objects.items.isNotEmpty() && cursors.add(cursor))
            } while (cursor != null)
        }
        next = folders.cursor; require(next == null || folders.items.isNotEmpty() && folderCursors.add(next))
    } while (next != null)
    val credentials = members.mapNotNull(MdbxLoginPayload::credentialMetadata)
    require(credentials.map { it.getValue("passwordId") }.distinct().size == credentials.size)
    val ordered = members.sortedWith(compareBy<MdbxDetail>(
        { MdbxLoginPayload.credentialMetadata(it)?.get("groupOrder")?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE },
        { MdbxLoginPayload.credentialMetadata(it)?.get("passwordOrder")?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }, { it.item.id }))
    validateProjectRows(ordered, ordered.map(MdbxLoginPayload::decode))
    return ordered
}

internal fun validateProjectRows(rows: List<MdbxDetail>, edited: List<MdbxLoginDraft>) {
    require(edited.size == rows.size && rows.size in 1..128 && edited.all { it.title.isNotBlank() && it.title.length <= 512 })
    rows.indices.groupBy { index -> MdbxLoginPayload.credentialMetadata(rows[index])?.get("groupId")?.jsonPrimitive?.content ?: rows[index].item.id }
        .values.forEach { indexes -> require(indexes.map { edited[it].username }.distinct().size == 1) }
}
