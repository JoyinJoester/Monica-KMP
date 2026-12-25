package com.monicapass.kmp.providers

import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.presentation.PasswordFilterFacts
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.net.URI

/** An in-process, revocable source. Never serialize its choices or put passwords in picker state. */
internal class NativeLoginSource(val kind: ProviderSearchKind, val id: String, val name: String,
    val current: () -> Boolean, private val list: suspend () -> List<LoginSummary>,
    private val read: suspend (String) -> LoginValue?, private val target: (suspend (String) -> Pair<String,List<String>>?)? = null,
    private val filterList: (suspend () -> List<LoginSummary>)? = null,
    private val folderList: suspend () -> List<LoginFolder> = { emptyList() },
    private val filterBaseList: (suspend () -> List<LoginSummary>)? = null) {
    val sourceKey: String get() = if (kind == ProviderSearchKind.KEEPASS) id else kind.name.lowercase() + ":" + id
    suspend fun passwordSummaries(withFacts: Boolean = true): List<LoginSummary> {
        check(current()); return (if (withFacts) filterList?.invoke() ?: filterBaseList?.invoke() ?: list() else filterBaseList?.invoke() ?: list()).also { currentCoroutineContext().ensureActive(); check(current()) }
    }
    suspend fun folders(): List<LoginFolder> {
        check(current()); return folderList().also { currentCoroutineContext().ensureActive(); check(current()) }
    }
    suspend fun siteFor(summary: LoginSummary): Pair<String,List<String>>? {
        check(current())
        val metadata = if (target == null) summary.username to summary.urls else target.invoke(summary.id)
        currentCoroutineContext().ensureActive(); check(current()); return metadata
    }
    suspend fun summaries(): List<LoginSummary> {
        check(current()); return list().also { currentCoroutineContext().ensureActive(); check(current()) }
    }
    suspend fun resolve(entry: String): LoginValue? {
        check(current()); return read(entry).also { currentCoroutineContext().ensureActive(); check(current()) }
    }
    override fun toString() = "NativeLoginSource(<redacted>)"
}
internal class LoginFolder(val id: String, val name: String, val parentId: String? = null)
internal class LoginSummary(val id: String, val title: String, val username: String, val urls: List<String>,
    val folderId: String? = null, val facts: PasswordFilterFacts = PasswordFilterFacts(),
    val previewTitle: String = title, val previewUsername: String = username,
    val previewUrl: String = urls.firstOrNull().orEmpty())

/** Keep the full URL in the search index. Only a web origin may reach list text or artwork. */
internal fun passwordWebsitePreview(value: String): String {
    val input = value.trim()
    if (input.isEmpty()) return ""
    val explicitScheme = input.startsWith("https://", true) || input.startsWith("http://", true)
    val uri = runCatching { URI(if (explicitScheme) input else "https://$input") }.getOrNull() ?: return ""
    val host = uri.host ?: return ""
    if (uri.rawUserInfo != null || uri.port > 65535 || uri.port == 0 || uri.rawAuthority.endsWith(':')) return ""
    if (!explicitScheme && '.' !in host && ':' !in host && !host.equals("localhost", true)) return ""
    return if (explicitScheme) "${uri.scheme}://${uri.rawAuthority}" else uri.rawAuthority
}

private fun NativeKeePassEntry.passwordSummary(facts: PasswordFilterFacts = PasswordFilterFacts(favorite = favorite)) =
    LoginSummary(id, title, userName, listOf(url), groupId, facts,
        previewTitle = if (plainLoginTitle) title else "",
        previewUsername = if (plainLoginUsername) userName else "",
        previewUrl = if (plainLoginUrl) url else "")

internal class LoginValue(val username: String, val password: String, val urls: List<String>) {
    fun usable() = listOf(username,password).all { it.length <= 4096 && '\u0000' !in it } && password.isNotEmpty()
    override fun toString() = "LoginValue(<redacted>)"
}

internal fun keepassLoginSource(id: String, name: String, native: NativeKeePassSession, view: NativeKeePassWorkspace,
    current: () -> Boolean): NativeLoginSource = keepassLoginSource(id, name, native, view, false, current)

internal fun keepassLoginSource(id: String, name: String, native: NativeKeePassSession, view: NativeKeePassWorkspace,
    summariesOnly: Boolean, current: () -> Boolean): NativeLoginSource {
    val eligible = view.entries.filter { !it.recycled && it.fillEligible }
    val passwords = view.entries.filter { !it.recycled && it.passwordListEligible }
    return NativeLoginSource(ProviderSearchKind.KEEPASS, id, name, current, {
        native.validateRevision(view.revision)
        eligible.map { LoginSummary(it.id, it.title, it.userName, listOf(it.url), it.groupId) }
    }, read@{ key ->
        if (summariesOnly || eligible.none { it.id == key }) return@read null
        val detail = native.checkedEntry(key, view.revision)
        if (detail.entry.id != key || detail.entry.recycled || detail.sourceRevision != view.revision) return@read null
        fun field(name: String) = detail.fields.singleOrNull { it.name == name }?.takeIf { it.value == it.displayValue }?.value
        val password = field("Password") ?: return@read null
        if (listOf("UserName","URL").any { name -> detail.fields.any { it.name == name } && field(name) == null }) return@read null
        LoginValue(field("UserName").orEmpty(), password, listOf(field("URL").orEmpty())).takeIf { it.usable() }
    }, filterList = {
        native.validateRevision(view.revision)
        passwords.map { row ->
            currentCoroutineContext().ensureActive(); check(current())
            val detail = native.checkedEntry(row.id, view.revision)
            check(detail.sourceRevision == view.revision && !detail.entry.recycled)
            val fields = detail.fields.associate { it.name to it.displayValue }
            row.passwordSummary(passwordFilterFacts(fields, detail.attachments.isNotEmpty(),
                row.groupId == view.rootGroupId, detail.tags.any { it.equals("favorite", true) }))
        }
    }, filterBaseList = {
        native.validateRevision(view.revision)
        passwords.map { it.passwordSummary() }
    }, folderList = {
        native.validateRevision(view.revision)
        view.groups.filterNot { it.recycled }.map { LoginFolder(it.id, it.name, it.parentId) }
    })
}

internal fun mdbxLoginSource(connection: SavedMdbxConnection, native: MdbxWorkspaceSession, rev: MdbxRevision,
    current: () -> Boolean): NativeLoginSource {
    suspend fun <T> pages(fetch: suspend (String?) -> MdbxPage<T>): List<T> {
        val result = mutableListOf<T>(); val seen = mutableSetOf<String>(); var cursor: String? = null
        do {
            currentCoroutineContext().ensureActive(); check(current())
            val page = fetch(cursor)
            result.addAll(page.items); cursor = page.cursor
            check(result.size <= 100_000 && (cursor == null || seen.add(cursor)))
        } while (cursor != null)
        return result
    }
    return NativeLoginSource(ProviderSearchKind.MDBX, connection.location, connection.name, current, {
        val folders = pages { native.folders(it, rev) }
        val byId = folders.associateBy { it.id }
        fun live(id: String): Boolean {
            val seen = mutableSetOf<String>(); var next: String? = id
            while (next != null) { val f = byId[next] ?: return false; if (f.deleted || !seen.add(next)) return false; next = f.parentId }
            return true
        }
        val found = mutableListOf<LoginSummary>()
        for (folder in folders.filterNot { it.deleted }) {
            if (!live(folder.id)) continue
            for (item in pages { native.items(folder.id, rev, it) }) {
                if (item.folderId == folder.id && item.type == "login" && item.schema == 1u && !item.deleted)
                    found += LoginSummary(item.id, item.title, "", emptyList(), folder.id,
                        PasswordFilterFacts(favorite = item.favorite))
            }
        }
        found
    }, read@{ key ->
        val value = native.exportItem(key, rev)
        if (value.item.id != key || value.item.deleted || value.item.type != "login" || value.item.schema != 1u) return@read null
        val login = runCatching { MdbxLoginPayload.decode(value) }.getOrNull() ?: return@read null
        LoginValue(login.username,login.password,listOf(login.website)).takeIf { it.usable() }
    }, filterList = {
        val folders = pages { native.folders(it, rev) }
        val byId = folders.associateBy { it.id }
        fun live(folder: MdbxFolder): Boolean {
            val seen = hashSetOf<String>(); var at: MdbxFolder? = folder
            while (at != null) { if (at.deleted || !seen.add(at.id)) return false
                val parent = at.parentId ?: return true; at = byId[parent] ?: return false }
            return true
        }
        buildList {
            for (folder in folders.filter(::live)) for (row in pages { native.items(folder.id, rev, it) }) {
                if (row.folderId != folder.id || row.type != "login" || row.schema != 1u || row.deleted) continue
                val detail = native.exportItem(row.id, rev)
                check(current()); currentCoroutineContext().ensureActive()
                val metadata = runCatching { MdbxLoginPayload.filterSummary(detail) }.getOrNull() ?: continue
                add(LoginSummary(row.id, row.title, metadata.first.first, metadata.first.second, folder.id, metadata.second.copy(favorite = row.favorite || metadata.second.favorite)))
            }
        }
    }, folderList = {
        val folders = pages { native.folders(it, rev) }
        val byId = folders.associateBy { it.id }
        folders.filter { folder ->
            val seen = hashSetOf<String>(); var at: MdbxFolder? = folder; var live = true
            while (at != null) { if (at.deleted || !seen.add(at.id)) { live = false; break }
                val parent = at.parentId ?: break; at = byId[parent]; if (at == null) live = false }
            live
        }.map { LoginFolder(it.id, it.title, it.parentId) }
    }, target = { key ->
        val detail = native.exportItem(key, rev)
        if (detail.item.id != key || detail.item.deleted) null else runCatching { MdbxLoginPayload.site(detail) }.getOrNull()
    })
}
