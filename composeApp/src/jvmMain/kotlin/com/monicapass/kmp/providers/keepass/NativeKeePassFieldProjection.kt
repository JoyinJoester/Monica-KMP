package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.models.Entry
import app.keemobile.kotpass.models.EntryValue
import app.keemobile.kotpass.models.Group
import java.util.UUID

/** One immutable database revision. Keep native references only, never resolved field values. */
internal class NativeKeePassFieldProjection(root: Group, recycleBin: UUID?) {
    private val entriesById = HashMap<UUID, Pair<Group, Entry>>()
    private val recycledByGroup = HashMap<UUID, Boolean>()
    private val context: KeePassEntryResolutionContext

    init {
        val entries = mutableListOf<Entry>()
        fun collect(group: Group, parentRecycled: Boolean) {
            val recycled = parentRecycled || group.uuid == recycleBin
            recycledByGroup.putIfAbsent(group.uuid, recycled)
            for (entry in group.entries) {
                entriesById.putIfAbsent(entry.uuid, group to entry)
                entries.add(entry)
            }
            group.groups.forEach { collect(it, recycled) }
        }
        collect(root, false)
        context = KeePassEntryResolutionContext(entries)
    }

    fun entry(id: UUID): Pair<Group, Entry> = entriesById[id] ?: failure(KeePassFailureCode.NOT_FOUND)
    fun isRecycled(group: Group): Boolean = recycledByGroup.getValue(group.uuid)

    fun value(entry: Entry, key: String): String = KeePassFieldReferenceResolver.getFieldValue(entry, key, context)

    fun fields(entry: Entry): List<NativeKeePassField> = entry.fields.map { (key, value) ->
        val raw = value.content
        NativeKeePassField(key, raw, value is EntryValue.Encrypted,
            KeePassFieldReferenceResolver.resolveValue(raw, entry, context))
    }
}
