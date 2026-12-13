package com.monicapass.kmp.platform

import java.util.UUID
import kotlinx.serialization.json.*

internal class DesktopWriteUnconfirmed : Exception()

internal fun isValidTitlePrefix(value: String): Boolean =
    value.length in 1..128 && value.isNotBlank() && value.none(Char::isISOControl)

/** The grant retains one exact source lease, never a way to select another provider. UI dispatcher only. */
internal class DesktopLoginLibrary(
    val kind: String, val name: String, val sameSession: () -> Boolean, val current: () -> Boolean,
    private val list: suspend () -> List<Pair<String,String>>,
    private val revision: suspend (String,String) -> String,
    private val act: suspend (String,String,String?,() -> Boolean) -> Unit,
    private val desktopOwner: (() -> Boolean)? = null,
    private val credential: (suspend (Boolean) -> String?)? = null,
) {
    private data class Selection(val id: String, val title: String, val stamp: String)
    /** Keep selections private to one authorization, even if the same source is granted again. */
    fun newSession(manage: Boolean, titlePrefix: String?, allowed: () -> Boolean): suspend (JsonObject) -> JsonObject {
        if (titlePrefix != null) require(!manage && isValidTitlePrefix(titlePrefix))
        val handles = linkedMapOf<String, Selection>()
        return { req -> request(req, manage, titlePrefix, handles, allowed) }
    }

    private suspend fun request(req: JsonObject, manage: Boolean, titlePrefix: String?,
        handles: MutableMap<String, Selection>, allowed: () -> Boolean): JsonObject {
        fun live() = allowed() && current()
        check(live())
        val op = req.string("op")
        fun keys(vararg keys: String) = require(req.keys == setOf("op", *keys))
        val source = buildJsonObject { put("kind",kind); put("name",name) }
        return when (op) {
            "credential-check", "credential" -> {
                keys(); val read=checkNotNull(credential)
                val value=read(op=="credential"); check(live())
                buildJsonObject { if(op=="credential") put("token",checkNotNull(value)) else put("current",true) }
            }
            "owner" -> {
                keys(); checkNotNull(desktopOwner)
                check(desktopOwner() && live())
                buildJsonObject { put("unlocked",true) }
            }
            "sources", "catalog" -> {
                keys(); if (op == "catalog" && manage) throw SecurityException()
                buildJsonObject {
                    put("source",source); put("access",if (manage) "manage" else "read")
                    putJsonObject("protocol") {
                        put("version",1); put("capabilitiesAdvertised",true)
                        putJsonArray("operations") {
                            (if (manage) listOf("sources", "search", "open", "rename")
                            else listOf("sources", "search", "catalog", "catalogSearch", "catalogOpen"))
                                .forEach { add(it) }
                        }
                    }
                }
            }
            "search", "catalogSearch" -> {
                keys("query","offset"); if (op == "catalogSearch" && manage) throw SecurityException()
                val q = req.string("query"); require(q.length <= 128 && q.none(Char::isISOControl))
                val offset = req["offset"]!!.jsonPrimitive.let { require(!it.isString); it.int }.also { require(it in 0..100000) }
                val matches = list().asSequence().filter { (_,title) ->
                    title.isNotBlank() && title.length <= 256 && title.none(Char::isISOControl) &&
                        (titlePrefix == null || title.startsWith(titlePrefix)) && title.contains(q,true)
                }.drop(offset).take(26).toList()
                val items = buildJsonArray {
                    for ((id,title) in matches.take(25)) {
                        val handle = if (manage || op == "catalogSearch") {
                            val stamp = revision(id,title)
                            val key = UUID.randomUUID().toString()
                            if (handles.size >= 256) handles.remove(handles.keys.first())
                            handles[key] = Selection(id,title,stamp)
                            key
                        } else null
                        add(buildJsonObject { put("title",title); if (handle != null) put("handle",handle) })
                    }
                }
                check(live())
                buildJsonObject { put("source",source); put("items",items); if (matches.size > 25) put("nextOffset",offset+25) }
            }
            "catalogOpen", "open", "rename" -> {
                if (op == "catalogOpen" && manage || op != "catalogOpen" && !manage) throw SecurityException()
                val title = if (op == "rename") {
                    keys("handle","title"); req.string("title").also { require(it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) && '{' !in it) }
                } else { keys("handle"); null }
                val selected = checkNotNull(handles.remove(req.string("handle")))
                if (op == "catalogOpen") require(titlePrefix == null || selected.title.startsWith(titlePrefix))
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
}
