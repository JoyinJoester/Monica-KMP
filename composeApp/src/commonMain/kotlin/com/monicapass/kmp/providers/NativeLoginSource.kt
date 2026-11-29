package com.monicapass.kmp.providers

import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** An in-process, revocable source. Never serialize its choices or put passwords in picker state. */
internal class NativeLoginSource(val kind: ProviderSearchKind, val id: String, val name: String,
    val current: () -> Boolean, private val list: suspend () -> List<LoginSummary>,
    private val read: suspend (String) -> LoginValue?, private val target: (suspend (String) -> Pair<String,List<String>>?)? = null) {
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
internal class LoginSummary(val id: String, val title: String, val username: String, val urls: List<String>)
internal class LoginValue(val username: String, val password: String, val urls: List<String>) {
    fun usable() = listOf(username,password).all { it.length <= 4096 && '\u0000' !in it } && password.isNotEmpty()
    override fun toString() = "LoginValue(<redacted>)"
}

internal fun keepassLoginSource(id: String, name: String, native: NativeKeePassSession, view: NativeKeePassWorkspace,
    current: () -> Boolean): NativeLoginSource {
    val eligible = view.entries.filter { !it.recycled && it.fillEligible }
    return NativeLoginSource(ProviderSearchKind.KEEPASS, id, name, current, {
        native.validateRevision(view.revision)
        eligible.map { LoginSummary(it.id, it.title, it.userName, listOf(it.url)) }
    }, read@{ key ->
        if (eligible.none { it.id == key }) return@read null
        val detail = native.checkedEntry(key, view.revision)
        if (detail.entry.id != key || detail.entry.recycled || detail.sourceRevision != view.revision) return@read null
        fun field(name: String) = detail.fields.singleOrNull { it.name == name }?.takeIf { it.value == it.displayValue }?.value
        val password = field("Password") ?: return@read null
        if (listOf("UserName","URL").any { name -> detail.fields.any { it.name == name } && field(name) == null }) return@read null
        LoginValue(field("UserName").orEmpty(), password, listOf(field("URL").orEmpty())).takeIf { it.usable() }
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
                    found += LoginSummary(item.id,item.title,"",emptyList())
            }
        }
        found
    }, read@{ key ->
        val value = native.exportItem(key, rev)
        if (value.item.id != key || value.item.deleted || value.item.type != "login" || value.item.schema != 1u) return@read null
        val login = runCatching { MdbxLoginPayload.decode(value) }.getOrNull() ?: return@read null
        LoginValue(login.username,login.password,listOf(login.website)).takeIf { it.usable() }
    }, target = { key ->
        val detail = native.exportItem(key, rev)
        if (detail.item.id != key || detail.item.deleted) null else runCatching { MdbxLoginPayload.site(detail) }.getOrNull()
    })
}
