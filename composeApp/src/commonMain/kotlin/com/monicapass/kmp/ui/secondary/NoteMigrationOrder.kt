package com.monicapass.kmp.ui.secondary

/** Reorder only the visible slots: a category/tag/search must never move hidden notes. */
internal fun mergeVisibleNoteOrder(allIds: List<String>, visibleIds: List<String>): List<String> {
    val all = allIds.distinct()
    val visible = visibleIds.distinct().filter { it in all }
    val visibleSet = visible.toSet()
    val replacements = visible.iterator()
    return all.map { if (it in visibleSet) replacements.next() else it }
}

internal fun <T> orderNoteItems(items: List<T>, orderedIds: List<String>, idOf: (T) -> String): List<T> {
    val byId = items.associateBy(idOf)
    val existing = orderedIds.distinct().mapNotNull(byId::get)
    val included = existing.map(idOf).toSet()
    return existing + items.filterNot { idOf(it) in included }
}
