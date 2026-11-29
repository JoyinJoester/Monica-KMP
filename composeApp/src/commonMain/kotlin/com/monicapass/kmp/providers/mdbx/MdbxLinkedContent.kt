package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.providers.StrictVaultJson
import kotlinx.serialization.json.*

/** Only follow exact native IDs. Never infer a link from the title, a Room row number or a username. */
internal suspend fun MdbxWorkspaceSession.linkedContent(expected: MdbxRevision, owner: MdbxDetail): List<MdbxItem> {
    val group = MdbxLoginPayload.groupId(owner)
    val members = if (group == null) listOf(reveal(owner.item.id, expected)) else readLoginProject(expected, group)
    require(members.any { it.item == owner.item && it.payload == owner.payload })
    val owners = members.associate { it.item.id to MdbxLoginPayload.boundNote(it) }
    val notes = owners.values.filterNotNull().toSet()
    val matches = mutableListOf<MdbxItem>(); val seen = mutableSetOf<String>()
    val folderIds = mutableSetOf<String>(); val folderPages = mutableSetOf<String>(); var next: String? = null
    do {
        val folders = folders(next, expected)
        for (folder in folders.items) {
            require(folderIds.add(folder.id) && !folder.deleted && folderIds.size <= 2048)
            val pages = mutableSetOf<String>(); var cursor: String? = null
            do {
                val page = items(folder.id, expected, cursor)
                for (item in page.items) {
                    require(!item.deleted && seen.add(item.id) && seen.size <= 32_768)
                    if (item.type !in setOf("note", "totp") && item.id !in notes) continue
                    require(item.type in setOf("note", "totp") && item.schema == 1u)
                    if (item.type == "note" && item.id !in notes) continue
                    val record = reveal(item.id, expected); require(record.item == item)
                    val root = StrictVaultJson.parseObject(record.payload, 1024 * 1024)
                    val reverse = root["bound_password_entry_id"]?.takeUnless { it == JsonNull || it == JsonPrimitive("") }?.let {
                        (it as JsonPrimitive).also { v -> require(v.isString && v.content.isNotBlank()) }.content
                    }
                    if (item.id in notes) require(item.type == "note" && (reverse == null || owners[reverse] == item.id))
                    if (item.id !in notes && reverse !in owners) continue
                    require(MdbxSecureFields.read(record) != null); matches += item
                }
                cursor = page.cursor; require(cursor == null || page.items.isNotEmpty() && pages.add(cursor))
            } while (cursor != null)
        }
        next = folders.cursor; require(next == null || folders.items.isNotEmpty() && folderPages.add(next))
    } while (next != null)
    require(matches.map { it.id }.containsAll(notes))
    return matches.sortedWith(compareBy({ it.type }, { it.title }, { it.id }))
}
