package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.keepass.NativeKeePassWorkspace
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

internal enum class PrivateField { TITLE, USERNAME, NOTES }

internal fun browserOrigin(value: String): String? {
    val url = (if ("://" in value) value else "https://$value").toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || loginSite(value) != url.host) return null
    return "https://" + url.host + if (url.port == 443) "" else ":" + url.port
}

/** Only prioritize candidates independently admitted by the authenticated document. */
internal class BrowserSelection(val origin: String, private val source: String, private val id: String,
    private val checkRevision: suspend () -> Unit) {
    fun matches(source: String, id: String) = this.source == source && this.id == id
    suspend fun validate() = checkRevision()
}

internal class BrowserHandoff(private val clock: () -> Long = System::nanoTime) {
    private var pending: BrowserSelection? = null
    private var generation = 0L
    private var valid: () -> Boolean = { false }
    private var owner: UUID? = null
    private var profile: String? = null
    fun revoke(client: UUID?, profile: String?) {
        if (client != null && client == owner || profile != null && profile == this.profile) clear()
    }
    fun offer(selection: BrowserSelection, client: UUID? = null, profile: String? = null, current: () -> Boolean) {
        owner = client
        this.profile = profile
        generation++
        val start = clock()
        pending = selection
        valid = { clock() - start < 60_000_000_000L && current() }
    }
    fun clear() {
        generation++
        pending = null
        owner = null
        profile = null
        valid = { false }
    }
    fun prune() { if (pending != null && !valid()) clear() }
    suspend fun take(origin: String): BrowserSelection? {
        val hint = pending ?: return null
        val current = valid
        val token = generation
        pending = null
        try {
            if (origin != hint.origin || !current()) return null
            hint.validate()
            return hint.takeIf { token == generation && current() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return null }
        finally { if (token == generation) clear() }
    }
}

internal class OrganizationRequest(val site: String, val group: String)

internal class OrganizationPreview(
    val source: DesktopLoginLibrary, val prompt: DesktopAgentConnections.Prompt, val revision: String,
    val root: String, val targets: Map<String, String>, val suggested: String?, val rows: List<DesktopLoginRow>,
    val current: () -> Boolean,
) {
    val request = checkNotNull(prompt.proposal)
    var submitted = false
}

internal fun organizationPreview(source: DesktopLoginLibrary, prompt: DesktopAgentConnections.Prompt, catalog: AgentCatalog,
    workspace: NativeKeePassWorkspace, policy: AgentReadPolicy, current: () -> Boolean): OrganizationPreview {
    val request = checkNotNull(prompt.proposal)
    check(current() && workspace.writable && source.kind == "kdbx" && policy.permitsSource(source.sourceId))
    val rows = catalog.rows.filter { row ->
        row.ungrouped && row.folderId == workspace.rootGroupId && row.websites.any { loginSite(it) == request.site } &&
            catalog.matches(row, source.sourceId, policy, AgentOperation.REPORT)
    }
    val destinations = workspace.groups.filter { group ->
        group.id != workspace.rootGroupId && group.acceptsLoginMoves && group.id in catalog.folderNames &&
            policy.permits(source.sourceId, "", checkNotNull(catalog.path(group.id)))
    }
    val names = destinations.associate { it.id to catalog.folderNames.getValue(it.id) }
    val counts = names.values.groupingBy { it }.eachCount()
    val targets = names.filterValues { counts[it] == 1 }
    val suggested = destinations.singleOrNull { it.name.equals(request.group, true) || names[it.id].equals(request.group, true) }
        ?.id?.takeIf { it in targets }
    return OrganizationPreview(source, prompt, workspace.revision, catalog.folderNames.getValue(workspace.rootGroupId),
        targets, suggested, rows, current)
}
