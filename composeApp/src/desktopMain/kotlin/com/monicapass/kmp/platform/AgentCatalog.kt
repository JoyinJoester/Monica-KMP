package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.LoginFolder

/** Metadata shared by the rule picker and the authorization check. Never resolve login values. */
internal class AgentCatalog(folders: List<LoginFolder>, val rows: List<DesktopLoginRow>) {
    private val byId = folders.associateBy { it.id }
    private val ancestors = mutableMapOf<String, List<String>>()
    init {
        require(byId.size == folders.size && rows.map { it.id }.toSet().size == rows.size)
    }

    // Missing or cyclic ancestry cannot establish that an item is outside an excluded folder.
    fun path(folderId: String?): List<String>? {
        if (folderId == null) return emptyList()
        ancestors[folderId]?.let { return it }
        val path = linkedSetOf<String>()
        var next: String? = folderId
        while (next != null) {
            if (!path.add(next)) return null
            val folder = byId[next] ?: return null
            next = folder.parentId
        }
        return path.toList().also { ancestors[folderId] = it }
    }

    val folderNames = byId.keys.mapNotNull { id ->
        path(id)?.let { ids -> id to ids.asReversed().joinToString(" / ") { byId.getValue(it).name } }
    }.toMap()

    fun matches(row: DesktopLoginRow, source: String, policy: AgentReadPolicy): Boolean =
        path(row.folderId)?.let { policy.permits(source, row.id, it) } == true
}

// Local categories and Bitwarden encode nesting in names, whereas KeePass has explicit parents.
internal fun namedFolders(names: Map<String, String>): List<LoginFolder> {
    val ids = names.entries.groupBy({ it.value }, { it.key })
    return names.map { (id, name) ->
        val parent = generateSequence(name) { it.substringBeforeLast('/', "").ifEmpty { null } }
            .drop(1).firstOrNull { it in ids }
        LoginFolder(id, if (parent == null) name else name.removePrefix("$parent/"), parent?.let { ids.getValue(it).single() })
    }
}
