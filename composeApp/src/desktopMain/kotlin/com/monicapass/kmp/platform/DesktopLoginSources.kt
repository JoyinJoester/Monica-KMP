package com.monicapass.kmp.platform

import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.*

/** Only adapter that knows about application navigation and the active provider. */
internal object DesktopLoginSources {
    fun available(app: VaultAppState, bringToFront: () -> Unit): List<DesktopLoginLibrary> {
        if (!app.isUnlocked) return emptyList()
        val generation = app.desktopSessionVersion
        val epoch = app.providers.desktopLibraryEpoch
        val nav = app.providers.navigationRevision
        fun active() = app.isUnlocked && app.desktopSessionVersion == generation && app.providers.desktopLibraryEpoch == epoch && app.providers.navigationRevision == nav
        fun local(id: String) = app.entries.single { it.id == id && searchableLocalEntry(it) }
        return buildList {
            add(DesktopLoginLibrary("local","Monica",::active,::active,
                { app.entries.filter(::searchableLocalEntry).map { LoginTitle(it.id, it.title) } },
                { id,title -> localSearchRevision(local(id).also { check(it.title == title) }) }, { id,stamp,title,allowed ->
                    check(active() && !app.desktopWorkspace.hasUnsavedChanges)
                    if (title == null) { app.providers.hide(); app.openLocalSearchResult(id); check(app.requestedPasswordDetailId == id); bringToFront() }
                    else app.renameDesktopLogin(id, stamp, title) { active() && allowed() }
                }, sourceId = "local", privateMatches = { ids, query, notes ->
                    app.entries.mapNotNull { entry ->
                        val text = if (notes) entry.notes else entry.username
                        entry.id.takeIf { it in ids && text.contains(query, true) }
                    }.toSet()
                }, catalog = {
                    val categories = app.categoryRecords.associate { it.id to it.name }
                    val byName = categories.entries.groupBy({ it.value }, { it.key })
                    val rows = app.entries.filter(::searchableLocalEntry).map { entry ->
                        val folder = entry.categoryId ?: byName[entry.category]?.single()
                        DesktopLoginRow(entry.id, entry.title, folder, entry.hostMatchWebsites, entry.username)
                    }
                    AgentCatalog(namedFolders(categories), rows)
                }))
            app.providers.loginSources().filter { it.kind == ProviderSearchKind.KEEPASS || it.kind == ProviderSearchKind.BITWARDEN }.forEach { src ->
                val type = src.kind; val identity = src.id
                // Renew the view of this exact source after writes, never rebind to another open/session.
                fun native() = if (active()) app.providers.loginSources().singleOrNull { it.kind == type && it.id == identity } else null
                suspend fun catalog(report: Boolean): AgentCatalog {
                    val library = checkNotNull(native())
                    val folders = library.folders()
                    val hierarchy = if (type == ProviderSearchKind.BITWARDEN)
                        namedFolders(folders.associate { it.id to it.name }) else folders
                    return AgentCatalog(hierarchy, app.providers.desktopLoginRows(library, report))
                }
                add(DesktopLoginLibrary(if (type == ProviderSearchKind.KEEPASS) "kdbx" else "bitwarden",src.name,::active,
                    { native() != null }, { app.providers.desktopLoginRows(checkNotNull(native())).map { LoginTitle(it.id, it.title) } },
                    { id,title -> app.providers.desktopLoginVersion(checkNotNull(native()),id,title) }, { id,_,title,allowed ->
                        check(active() && !app.desktopWorkspace.hasUnsavedChanges)
                        app.providers.actOnDesktopLogin(checkNotNull(native()),id,title,allowed)
                        if (title == null) bringToFront()
                    }, sourceId = src.sourceKey, catalog = { catalog(false) }, reportCatalog = { catalog(true) },
                    privateMatches = { ids, query, notes -> app.providers.privateLoginMatches(src, ids, query, notes) },
                    passwordRisks = if (type == ProviderSearchKind.KEEPASS) {
                        { ids -> app.providers.desktopPasswordRisks(src, ids) }
                    } else null))
            }
        }
    }
}
