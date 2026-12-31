package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultFolderNode
import java.util.UUID

private fun folderUuid(value: String) = UUID.nameUUIDFromBytes(value.encodeToByteArray()).toString()

// Local category menus use slash-delimited paths. Keep the leaf identity on rename or move.
internal fun List<VaultCategory>.syncPaths(): Map<String, List<VaultFolderNode>> {
    val local = filter { it.bitwardenVaultId == null && it.bitwardenFolderId == null && it.mdbxDatabaseId == null }
    val nodes = local.associate { category ->
        category.name to (category.nearbyPath.lastOrNull()?.id ?: folderUuid("monica-folder/" + category.id))
    }
    return local.associate { category ->
        val saved = category.nearbyPath
        val parts = category.name.split('/')
        val path = when {
            saved.isNotEmpty() && category.name == saved.joinToString("/") { it.title } -> saved
            parts.size > 128 || parts.any { it.isBlank() } -> listOf(VaultFolderNode(nodes.getValue(category.name), category.name))
            else -> buildList<VaultFolderNode> {
                var key = ""
                for (title in parts) {
                    key = if (key.isEmpty()) title else key + "/" + title
                    add(VaultFolderNode(nodes[key] ?: folderUuid("monica-prefix/" + key), title, lastOrNull()?.id))
                }
            }
        }
        category.id to path
    }
}

internal class NearbyFolders(source: List<VaultCategory>, private val createId: () -> String) {
    val values = source.associateByTo(linkedMapOf()) { it.id }
    private val paths = source.syncPaths().toMutableMap()
    private val byNode = paths.entries.associateTo(mutableMapOf()) { (id, path) -> path.last().id to values.getValue(id) }
    private val byTitle = byNode.values.associateByTo(mutableMapOf()) { it.name }

    private fun save(current: VaultCategory?, path: List<VaultFolderNode>): VaultCategory {
        val name = path.joinToString("/") { it.title }
        val node = path.last()
        val category = current?.copy(name = name, nearbyPath = path)
            ?: VaultCategory("nearby-" + node.id, name, values.size, nearbyPath = path)
        check(current != null || category.id !in values)
        if (current != null) byTitle.remove(current.name)
        values[category.id] = category
        paths[category.id] = path
        byNode[node.id] = category
        byTitle[name] = category
        return category
    }

    fun install(row: NearbyRecord, replacing: String? = null): NearbyRecord {
        var category: VaultCategory? = null
        var path = emptyList<VaultFolderNode>()
        for (node in row.path) {
            val current = byNode[node.id]
            val next = path + node
            category = when {
                current == null -> save(null, next)
                current.id == replacing && row.folderId != null -> {
                    val updated = save(current, next)
                    for ((id, child) in paths) {
                        val index = child.indexOfFirst { it.id == node.id }
                        if (index >= 0 && index < child.lastIndex) save(values.getValue(id), next + child.drop(index + 1))
                    }
                    updated
                }
                else -> current
            }
            path = paths.getValue(category.id)
        }
        val name = row.login?.category.orEmpty()
        if (category == null && name.isNotBlank() && name != "未分类") {
            category = byTitle.getOrPut(name) {
                VaultCategory(createId(), name, values.size).also { values[it.id] = it }
            }
        }
        return row.copy(path = path, login = row.login?.copy(category = category?.name ?: "未分类", categoryId = category?.id,
            legacyCategoryId = category?.legacyAndroidId), secure = row.secure?.copy(categoryId = category?.id,
            legacyCategoryId = category?.legacyAndroidId), folderId = row.folderId?.let { checkNotNull(category).id })
    }
}
