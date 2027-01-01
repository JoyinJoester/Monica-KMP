package com.monicapass.kmp.platform

import java.util.UUID
import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.AgentReadPolicy
import kotlinx.serialization.json.*

internal class LoginTitle(val id: String, val title: String, val canOpen: Boolean = true)

internal class DesktopWriteUnconfirmed : Exception()

internal fun isValidTitlePrefix(value: String): Boolean =
    value.length in 1..128 && value.isNotBlank() && value.none(Char::isISOControl)

/** The grant retains one exact source lease, never a way to select another provider. UI dispatcher only. */
internal class DesktopLoginLibrary(
    val kind: String, val name: String, val sameSession: () -> Boolean, val current: () -> Boolean,
    private val list: suspend () -> List<LoginTitle>,
    private val revision: suspend (String,String) -> String,
    private val act: suspend (String,String,String?,() -> Boolean) -> Unit,
    private val desktopOwner: (() -> Boolean)? = null,
    private val credential: (suspend (Boolean) -> String?)? = null,
    val sourceId: String = kind,
    val catalog: (suspend () -> AgentCatalog)? = null,
    private val advertiseOpen: Boolean = true,
    private val recheck: (suspend (String) -> Unit)? = null,
    val reportCatalog: (suspend () -> AgentCatalog)? = catalog,
    private val privateMatches: (suspend (Set<String>, String, Boolean) -> Set<String>)? = null,
    val passwordRisks: (suspend (Set<String>) -> com.monicapass.kmp.providers.keepass.KeePassPasswordRisks)? = null,
) {
    companion object {
        /** One client sees one paged list. Source indexes stay private to this grant. */
        fun scoped(sources: List<DesktopLoginLibrary>, policy: AgentReadPolicy,
            review: Boolean = false, valid: () -> Boolean): DesktopLoginLibrary {
            require(sources.isNotEmpty() && sources.distinctBy { it.sourceId }.size == sources.size)
            require(sources.all { it.catalog != null && policy.permitsSource(it.sourceId) })
            val operation = if (review) AgentOperation.REVIEW else AgentOperation.SEARCH
            val openOperation = if (review) AgentOperation.REVIEW else AgentOperation.OPEN
            val allowOpen = policy.allows(openOperation)
            val single = sources.singleOrNull()
            fun source(key: String) = sources[key.substringBefore(':').toInt()]
            fun id(key: String) = key.substringAfter(':')
            fun current() = valid() && sources.all { it.current() }
            return DesktopLoginLibrary(single?.kind ?: "selection", single?.name ?: "Monica",
                { valid() && sources.all { it.sameSession() } }, ::current,
                list = {
                    check(policy.allows(operation))
                    buildList {
                        for ((index, library) in sources.withIndex()) {
                            val catalog = checkNotNull(library.catalog).invoke()
                            check(current())
                            for (row in catalog.rows) {
                                if (!catalog.matches(row, library.sourceId, policy, operation)) continue
                                val key = "$index:${row.id}"
                                val canOpen = allowOpen && (review || !policy.restrictSites ||
                                    catalog.matches(row, library.sourceId, policy, openOperation))
                                add(LoginTitle(key, row.title, canOpen))
                            }
                        }
                    }
                },
                revision = { key, title -> source(key).revision(id(key), title) },
                act = { key, stamp, title, allowed ->
                    check(title == null && current() && allowed())
                    source(key).act(id(key), stamp, null) { current() && allowed() }
                },
                advertiseOpen = allowOpen,
                recheck = { key ->
                    val library = source(key)
                    val catalog = checkNotNull(library.catalog).invoke()
                    val row = catalog.rows.single { it.id == id(key) }
                    check(current() && catalog.matches(row, library.sourceId, policy, openOperation))
                })
        }
    }

    // Private review details never enter the JSON catalog or its single-use handles.
    suspend fun privateCandidates(query: String, offset: Int, policy: AgentReadPolicy, field: PrivateField,
        allowed: () -> Boolean): List<LocalCandidate> {
        check(current() && allowed() && policy.allows(AgentOperation.REVIEW))
        val index = checkNotNull(catalog).invoke()
        check(current() && allowed())
        require(query.isNotBlank() && query.length <= 128)
        val visible = index.rows.filter { row ->
            row.title.isNotBlank() && row.title.length <= 256 && row.title.none(Char::isISOControl) &&
                index.matches(row, sourceId, policy, AgentOperation.REVIEW)
        }
        val matches = if (field == PrivateField.TITLE) null else
            checkNotNull(privateMatches).invoke(visible.mapTo(hashSetOf()) { it.id }, query, field == PrivateField.NOTES)
        check(current() && allowed())
        return visible.asSequence().filter { row ->
            matches?.contains(row.id) ?: row.title.contains(query, ignoreCase = true)
        }.drop(offset).take(26).toList().map { row ->
            val stamp = revision(row.id, row.title)
            suspend fun validate() {
                check(current())
                val fresh = checkNotNull(catalog).invoke()
                val same = fresh.rows.single { it.id == row.id }
                check(same == row && fresh.matches(same, sourceId, policy, AgentOperation.REVIEW))
                check(revision(row.id, row.title) == stamp && current())
            }
            val origin = row.websites.firstNotNullOfOrNull { url ->
                browserOrigin(url)?.takeIf { !policy.restrictSites || AgentOperation.REVIEW in policy.sites[loginSite(url)].orEmpty() }
            }
            val browser = origin?.let { BrowserSelection(it, sourceId, row.id, ::validate) }
            LocalCandidate(row.title, index.folderNames[row.folderId], row.websites.firstNotNullOfOrNull(::loginSite),
                maskedAccount(row.username), browser) {
                check(allowed())
                validate()
                check(allowed())
                act(row.id, stamp, null, allowed)
            }
        }
    }

    private data class Selection(val id: String, val title: String, val stamp: String)
    /** Keep selections private to one authorization, even if the same source is granted again. */
    fun newSession(manage: Boolean, titlePrefix: String?, allowed: () -> Boolean): suspend (JsonObject) -> JsonObject {
        require(!manage || recheck == null)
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
                            else if (advertiseOpen) listOf("sources", "search", "catalog", "catalogSearch", "catalogOpen")
                            else listOf("sources", "search", "catalog", "catalogSearch"))
                                .forEach { add(it) }
                        }
                    }
                }
            }
            "search", "catalogSearch" -> {
                val allWords = if ("allWords" in req && !manage) {
                    keys("query", "offset", "allWords")
                    req.getValue("allWords").jsonPrimitive.also { require(!it.isString) }.boolean
                } else {
                    keys("query", "offset")
                    false
                }
                if (op == "catalogSearch" && manage) throw SecurityException()
                val q = req.string("query"); require(q.length <= 128 && q.none(Char::isISOControl))
                val offset = req["offset"]!!.jsonPrimitive.let { require(!it.isString); it.int }.also { require(it in 0..100000) }
                val terms = if (allWords) q.trim().split(Regex("\\s+")) else listOf(q)
                val matches = list().asSequence().filter { row ->
                    val title = row.title
                    title.isNotBlank() && title.length <= 256 && title.none(Char::isISOControl) &&
                        (titlePrefix == null || title.startsWith(titlePrefix)) && terms.all { title.contains(it, ignoreCase = true) }
                }.drop(offset).take(26).toList()
                val items = buildJsonArray {
                    for (row in matches.take(25)) {
                        val id = row.id
                        val title = row.title
                        val handle = if (manage || (op == "catalogSearch" && row.canOpen)) {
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
                recheck?.invoke(selected.id)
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
