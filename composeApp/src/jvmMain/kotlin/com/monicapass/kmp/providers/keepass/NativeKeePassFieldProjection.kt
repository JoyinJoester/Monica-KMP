package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.models.Entry
import app.keemobile.kotpass.models.EntryValue
import app.keemobile.kotpass.models.Group
import java.util.UUID

/** One immutable database revision. Keep native references only, never resolved field values. */
internal class NativeKeePassFieldProjection(root: Group, recycleBin: UUID?) {
    private class GroupNode(val group: Group, val parent: GroupNode?, val position: Int, val recycled: Boolean)
    private val entriesById = HashMap<UUID, Pair<Group, Entry>>()
    private val groupsById = HashMap<UUID, GroupNode>()
    private val context: KeePassEntryResolutionContext

    init {
        val entries = mutableListOf<Entry>()
        fun collect(group: Group, parent: GroupNode?, position: Int) {
            val node = GroupNode(group, parent, position, parent?.recycled == true || group.uuid == recycleBin)
            groupsById.putIfAbsent(group.uuid, node)
            for (entry in group.entries) {
                entriesById.putIfAbsent(entry.uuid, group to entry)
                entries.add(entry)
            }
            group.groups.forEachIndexed { index, child -> collect(child, node, index) }
        }
        collect(root, null, 0)
        context = KeePassEntryResolutionContext(entries) { entriesById[it]?.second }
    }

    fun entry(id: UUID): Pair<Group, Entry> = entriesById[id] ?: failure(KeePassFailureCode.NOT_FOUND)
    private fun node(id: UUID) = groupsById[id] ?: failure(KeePassFailureCode.NOT_FOUND)
    fun group(id: UUID): Group = node(id).group
    fun parentOf(id: UUID): Group? = node(id).parent?.group
    fun containsGroup(id: UUID) = id in groupsById
    fun isRecycled(group: Group) = node(group.uuid).recycled
    fun activeGroup(id: UUID): Group {
        val target = node(id)
        if (target.recycled) failure(KeePassFailureCode.INVALID_OPERATION)
        return target.group
    }
    fun restoreTarget(previous: UUID?, root: Group) = previous?.takeIf { groupsById[it]?.recycled == false } ?: root.uuid

    fun isAncestor(ancestor: UUID, target: UUID): Boolean {
        var current = groupsById[target]
        while (current != null) {
            if (current.group.uuid == ancestor) return true
            current = current.parent
        }
        return false
    }

    /** Follow the indexed path in the working tree, which may already contain a removal. */
    fun changeGroup(root: Group, id: UUID, block: (Group) -> Group): Group {
        val path = ArrayDeque<GroupNode>()
        var target = node(id)
        while (target.parent != null) {
            path.addFirst(target)
            target = checkNotNull(target.parent)
        }
        fun update(current: Group): Group {
            val child = path.removeFirstOrNull() ?: return block(current)
            val children = current.groups.toMutableList()
            val position = if (children.getOrNull(child.position)?.uuid == child.group.uuid) child.position
                else children.indexOfFirst { it.uuid == child.group.uuid }
            if (position < 0) failure(KeePassFailureCode.NOT_FOUND)
            children[position] = update(children[position])
            return current.copy(groups = children)
        }
        return update(root)
    }

    // Only retain the ordering of the most recently browsed history, never resolved titles.
    private var orderedEntry: UUID? = null
    private var order = IntArray(0)

    fun historyPage(entry: Entry, page: Int): List<NativeKeePassHistoryVersion> {
        val history = entry.history
        if (page < 0 || page.toLong() * KEEPASS_HISTORY_PAGE_SIZE >= history.size) failure(KeePassFailureCode.NOT_FOUND)
        if (orderedEntry != entry.uuid) {
            order = history.indices.sortedWith(compareByDescending<Int> {
                history[it].times?.lastModificationTime?.toEpochMilli()
            }.thenByDescending { it }).toIntArray()
            orderedEntry = entry.uuid
        }
        val start = page * KEEPASS_HISTORY_PAGE_SIZE
        return List(minOf(KEEPASS_HISTORY_PAGE_SIZE, history.size - start)) { offset ->
            val index = order[start + offset]
            historyVersion(index, history[index])
        }
    }

    fun historyVersion(index: Int, version: Entry) = NativeKeePassHistoryVersion(
        index, value(version, "Title"), version.times?.lastModificationTime?.toEpochMilli(), version.fields.size,
    )

    fun value(entry: Entry, key: String): String = KeePassFieldReferenceResolver.getFieldValue(entry, key, context)

    fun fields(entry: Entry): List<NativeKeePassField> = entry.fields.map { (key, value) ->
        val raw = value.content
        NativeKeePassField(key, raw, value is EntryValue.Encrypted,
            KeePassFieldReferenceResolver.resolveValue(raw, entry, context))
    }
}
