package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.AgentReadPolicy
import java.net.IDN
import java.net.URI
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.LoginFolder

// Match a whole DNS name, never a suffix, wildcard, userinfo or a path fragment.
internal fun agentSite(value: String): String? {
    val host = value.trim().removeSuffix(".")
    if (host.isEmpty() || host.length > 253 || host.any { it.isWhitespace() || it.isISOControl() }) return null
    val ascii = runCatching { IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase() }.getOrNull() ?: return null
    return ascii.takeIf { it.length <= 253 && it.split('.').all { label -> label.length in 1..63 } &&
        (host.equals(ascii, true) || IDN.toUnicode(ascii).equals(host, true)) }
}

internal fun loginSite(value: String): String? {
    val text = value.trim()
    val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in listOf("https", "http")) return null
    val authority = uri.rawAuthority ?: return null
    if ('@' in authority || '%' in authority || authority.any(Char::isWhitespace)) return null
    val host = authority.substringBefore(':')
    if (':' in authority) {
        val port = authority.substringAfter(':')
        if (port.any { it !in '0'..'9' } || (port.toIntOrNull() ?: return null) !in 1..65535) return null
    }
    return agentSite(host)
}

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

    fun matches(row: DesktopLoginRow, source: String, policy: AgentReadPolicy,
        operation: AgentOperation = AgentOperation.SEARCH): Boolean {
        val folders = path(row.folderId) ?: return false
        if (operation !in policy.operations || !policy.permits(source, row.id, folders)) return false
        if (operation == AgentOperation.OPEN && AgentOperation.SEARCH !in policy.operations) return false
        if (!policy.restrictSites) return true
        // An open handle must be justified by search and open on the same website.
        return row.websites.any { website ->
            val permitted = policy.sites[loginSite(website) ?: return@any false].orEmpty()
            operation in permitted && (operation != AgentOperation.OPEN || AgentOperation.SEARCH in permitted)
        }
    }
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
