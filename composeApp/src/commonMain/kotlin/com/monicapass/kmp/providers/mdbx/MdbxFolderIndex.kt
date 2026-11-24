package com.monicapass.kmp.providers.mdbx

/** Present orphaned/cyclic folders at the root; never change native links to repair a view. */
class MdbxFolderIndex(folders: List<MdbxFolder>) {
    private val byId = folders.associateBy { it.id }
    private val parents = byId.mapValues { (id, folder) ->
        val seen = mutableSetOf(id)
        var cursor = folder.parentId
        var cycle = false
        while (cursor != null && cursor in byId) {
            if (!seen.add(cursor)) { cycle = true; break }
            cursor = byId[cursor]?.parentId
        }
        folder.parentId.takeUnless { cycle || it !in byId }
    }
    fun parent(id: String) = parents[id]?.let(byId::get)
    fun children(id: String?) = byId.values.filter { parents[it.id] == id }
    fun ancestors(id: String?): List<MdbxFolder> {
        val result = mutableListOf<MdbxFolder>(); val seen = mutableSetOf<String>()
        var cursor = id
        while (cursor != null && seen.add(cursor)) {
            val folder = byId[cursor] ?: break
            result += folder; cursor = parents[cursor]
        }
        return result.asReversed()
    }
}
