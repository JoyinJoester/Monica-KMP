package com.monicapass.kmp.platform

import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import java.util.UUID
import kotlinx.serialization.json.*

internal class DesktopWriteUnconfirmed : Exception()

/** The grant retains one exact source lease, never a way to select another provider. UI dispatcher only. */
internal class DesktopLoginLibrary(
    val kind: String, val name: String, val sameSession: () -> Boolean, val current: () -> Boolean,
    private val list: suspend () -> List<Pair<String,String>>,
    private val revision: suspend (String,String) -> String,
    private val act: suspend (String,String,String?,() -> Boolean) -> Unit,
) {
    private data class Selection(val id: String, val title: String, val stamp: String)
    private val handles = linkedMapOf<String,Selection>()

    suspend fun request(req: JsonObject, manage: Boolean, allowed: () -> Boolean): JsonObject {
        fun live() = allowed() && current()
        check(live())
        val op = req.string("op")
        fun keys(vararg keys: String) = require(req.keys == setOf("op", *keys))
        val source = buildJsonObject { put("kind",kind); put("name",name) }
        return when (op) {
            "sources", "catalog" -> {
                keys(); if (op == "catalog" && manage) throw SecurityException()
                buildJsonObject { put("source",source); put("access",if (manage) "manage" else "read") }
            }
            "search", "catalogSearch" -> {
                keys("query","offset"); if (op == "catalogSearch" && manage) throw SecurityException()
                val q = req.string("query"); require(q.length <= 128 && q.none(Char::isISOControl))
                val offset = req["offset"]!!.jsonPrimitive.let { require(!it.isString); it.int }.also { require(it in 0..100000) }
                val matches = list().asSequence().filter { (_,title) ->
                    title.isNotBlank() && title.length <= 256 && title.none(Char::isISOControl) && title.contains(q,true)
                }.drop(offset).take(26).toList()
                val items = buildJsonArray {
                    for ((id,title) in matches.take(25)) {
                        val stamp = if (manage) revision(id,title) else ""
                        val handle = if (manage) UUID.randomUUID().toString().also {
                            if (handles.size >= 256) handles.remove(handles.keys.first())
                            handles[it] = Selection(id,title,stamp)
                        } else null
                        add(buildJsonObject { put("title",title); if (handle != null) put("handle",handle) })
                    }
                }
                check(live())
                buildJsonObject { put("source",source); put("items",items); if (matches.size > 25) put("nextOffset",offset+25) }
            }
            "open", "rename" -> {
                if (!manage) throw SecurityException()
                val title = if (op == "rename") {
                    keys("handle","title"); req.string("title").also { require(it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) && '{' !in it) }
                } else { keys("handle"); null }
                val selected = checkNotNull(handles.remove(req.string("handle")))
                check(revision(selected.id,selected.title) == selected.stamp && live())
                try { act(selected.id,selected.stamp,title,allowed) }
                catch (e: Exception) {
                    if (title != null) throw DesktopWriteUnconfirmed()
                    throw e
                }
                buildJsonObject { put("status", if (title == null) "opened" else "renamed") }
            }
            else -> throw IllegalArgumentException()
        }
    }
    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.let { require(it.isString); it.content }

    companion object {
        fun available(app: VaultAppState, bringToFront: () -> Unit): List<DesktopLoginLibrary> {
            if (!app.isUnlocked) return emptyList()
            val generation = app.desktopSessionVersion
            val epoch = app.providers.desktopLibraryEpoch
            val nav = app.providers.navigationRevision
            fun active() = app.isUnlocked && app.desktopSessionVersion == generation && app.providers.desktopLibraryEpoch == epoch && app.providers.navigationRevision == nav
            fun local(id: String) = app.entries.single { it.id == id && searchableLocalEntry(it) }
            return buildList {
                add(DesktopLoginLibrary("local","Monica",::active,::active,
                    { app.entries.filter(::searchableLocalEntry).map { it.id to it.title } },
                    { id,title -> localSearchRevision(local(id).also { check(it.title == title) }) }, { id,stamp,title,allowed ->
                        check(active() && !app.desktopWorkspace.hasUnsavedChanges)
                        if (title == null) { app.providers.hide(); app.openLocalSearchResult(id); check(app.requestedPasswordDetailId == id); bringToFront() }
                        else app.renameDesktopLogin(id, stamp, title) { active() && allowed() }
                    }))
                app.providers.loginSources().filter { it.kind == ProviderSearchKind.KEEPASS || it.kind == ProviderSearchKind.BITWARDEN }.forEach { src ->
                    val type = src.kind; val identity = src.id
                    // Renew the view of this exact source after writes, never rebind to another open/session.
                    fun native() = if (active()) app.providers.loginSources().singleOrNull { it.kind == type && it.id == identity } else null
                    add(DesktopLoginLibrary(if (type == ProviderSearchKind.KEEPASS) "kdbx" else "bitwarden",src.name,::active,
                        { native() != null }, { app.providers.desktopLoginTitles(checkNotNull(native())) },
                        { id,title -> app.providers.desktopLoginVersion(checkNotNull(native()),id,title) }, { id,_,title,allowed ->
                            check(active() && !app.desktopWorkspace.hasUnsavedChanges)
                            app.providers.actOnDesktopLogin(checkNotNull(native()),id,title,allowed)
                            if (title == null) bringToFront()
                        }))
                }
            }
        }
    }
}
