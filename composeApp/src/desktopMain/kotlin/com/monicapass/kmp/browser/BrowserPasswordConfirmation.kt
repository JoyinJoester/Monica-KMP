package com.monicapass.kmp.browser

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.platform.BrowserHandoff
import com.monicapass.kmp.platform.DesktopCliUiDispatcher
import com.monicapass.kmp.vault.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The view holds summaries only. Vault reads and proposed writes require selection and proof. */
internal class BrowserPasswordConfirmation(
    private val vault: SecureVaultService, parentScope: CoroutineScope,
    private val document: BrowserDocumentIdentity, private val callerCurrent: () -> Boolean,
    private val respond: (JsonObject) -> Unit, private val abort: () -> Unit,
    private val localDevelopment: Boolean = false,
    private val bitwarden: BitwardenVaultService = JvmBitwardenVaultService(),
    private val nativeSources: () -> List<NativeLoginSource> = { emptyList() },
    private val action: BrowserLoginAction = BrowserLoginAction.Read(BrowserLoginAction.Fill.LOGIN),
    private val onSaved: () -> Unit = {},
    private val handoff: BrowserHandoff? = null,
) : AutoCloseable {
    private val monitor = Any()
    private val active = AtomicBoolean(true)
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val generation = vault.sessionGeneration
    private class Choice(val entryId: String, val hash: String, val sourceId: String? = null, val native: NativeLoginSource? = null)
    private class Credential(val username: String, val password: String, val otp: String? = null)
    private val mode = (action as? BrowserLoginAction.Read)?.mode
    private val save = action as? BrowserLoginAction.Save
    private var reviewedRevision = -1L
    private var newId: String? = null
    val creating get() = newId != null
    private val choices = linkedMapOf<String, Choice>()
    private val started = AtomicBoolean(false)
    private val mutable = MutableStateFlow(CredentialConfirmationViewState(kind = PasskeyOperationKind.ASSERT))
    val view = mutable.asStateFlow()
    init { job.invokeOnCompletion { close() } }
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            try {
                checkCurrent()
                val host = checkNotNull(document.url.toHttpUrlOrNull()).host
                val site = PasskeySitePolicy.validateWebOrigin(document.origin, host, localDevelopment)
                val candidates = vault.inspectCredentialSources(generation) { records, connections, items, revision ->
                    reviewedRevision = revision
                    val found = records.filter { entry ->
                        matches(entry) && (save?.username == null || save.username == entry.username) &&
                            (mode != BrowserLoginAction.Fill.OTP || browserTotp(entry, items) != null)
                    }.map { entry ->
                        Choice(entry.id, fingerprint(entry)) to PasskeyCandidate(entry.id, entry.username, entry.title, host)
                    }.toMutableList()
                    if (save != null) {
                        if (found.isEmpty() && save.username != null) {
                            val id = vault.createEntryId()
                            newId = id
                            found += Choice(id, "") to PasskeyCandidate(id, save.username, host, host)
                        }
                        return@inspectCredentialSources found
                    }
                    if (mode == BrowserLoginAction.Fill.OTP) return@inspectCredentialSources found
                    for (saved in connections.bitwarden) {
                        checkCurrent()
                        if (!connections.canSearch(saved)) continue
                        try {
                            val view = bitwarden.inspectCached(saved.account, saved.snapshot)
                            checkCurrent()
                            if (!saved.matchesSearchView(view)) continue
                            val hash = bitwardenSearchRevision(saved)
                            for (cipher in view.ciphers.filter(::matches)) {
                                val id = java.util.UUID.randomUUID().toString()
                                found += Choice(cipher.id, hash, saved.account.providerIdentity()) to
                                    PasskeyCandidate(id, cipher.values.getValue("username"), cipher.name, host,
                                        "Bitwarden · ${saved.account.email} · ${saved.account.vaultUrl}")
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: BitwardenVaultException) { /* An unreadable source cannot supply a credential. */ }
                    }
                    for (source in nativeSources().filter { it.kind != ProviderSearchKind.BITWARDEN }) {
                        checkCurrent()
                        try {
                            for (summary in source.summaries()) {
                                checkCurrent()
                                val meta = try { source.siteFor(summary) }
                                catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                                if (meta == null || meta.first.length !in 1..4096 || '\u0000' in meta.first ||
                                    !meta.second.any(::matchesNativeWebsite)) continue
                                val id = java.util.UUID.randomUUID().toString()
                                found += Choice(summary.id, "", native = source) to PasskeyCandidate(id, meta.first, summary.title, host,
                                    "${source.kind.name} 路 ${source.name}")
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { found.removeAll { it.first.native === source } }
                    }
                    found
                }
                if (mode == BrowserLoginAction.Fill.LOGIN && handoff != null) {
                    val hint = withContext(DesktopCliUiDispatcher) {
                        checkCurrent()
                        handoff.take(document.origin)
                    }
                    if (hint != null) candidates.sortByDescending { (choice, _) ->
                        val source = choice.native?.sourceKey ?: choice.sourceId?.let { "bitwarden:$it" } ?: "local"
                        hint.matches(source, choice.entryId)
                    }
                }
                synchronized(monitor) {
                    checkCurrent()
                    check(candidates.all { it.first.native?.current?.invoke() != false })
                    candidates.forEach { (choice, summary) -> choices[summary.id] = choice }
                    mutable.value = CredentialConfirmationViewState(phase = CredentialConfirmationPhase.CHOOSE,
                        kind = PasskeyOperationKind.ASSERT, site = site, candidates = candidates.map { it.second })
                }
            } catch (_: Exception) { close() }
        }
    }
    fun select(id: String) = synchronized(monitor) {
        if (!active.get() || mutable.value.phase != CredentialConfirmationPhase.CHOOSE) return@synchronized
        val selected = mutable.value.candidates.singleOrNull { it.id == id } ?: return@synchronized
        mutable.value = mutable.value.copy(phase = CredentialConfirmationPhase.VERIFY, account = selected, candidates = emptyList())
    }
    fun verify(password: String) {
        if (password.isEmpty()) return
        val account = synchronized(monitor) {
            if (!active.get() || mutable.value.phase != CredentialConfirmationPhase.VERIFY) null else mutable.value.account?.also {
                mutable.value = mutable.value.copy(phase = CredentialConfirmationPhase.PROCESSING, passwordRejected = false)
            }
        } ?: return
        scope.launch {
            try {
                val choice = synchronized(monitor) { checkNotNull(choices[account.id]) }
                if (save != null) {
                    saveConfirmed(choice, password, save)
                    return@launch
                }
                vault.executeCredentialSourceRead(generation, password, ::checkCurrent, read = { records, connections, items, revision ->
                    if (choice.native != null) {
                        val value = checkNotNull(choice.native.resolve(choice.entryId))
                        check(value.urls.any(::matchesNativeWebsite) && value.username == account.account && value.usable())
                        Credential(value.username, value.password)
                    } else if (choice.sourceId == null) {
                        val entry = records.singleOrNull { it.id == choice.entryId && matches(it) } ?: error("Account unavailable")
                        check(fingerprint(entry) == choice.hash) { "Account changed" }
                        if (mode == BrowserLoginAction.Fill.OTP) {
                            check(revision == reviewedRevision)
                            val data = checkNotNull(browserTotp(entry, items))
                            val code = generateVaultOtp(data, System.currentTimeMillis() / 1000)
                            check(code.isNotEmpty())
                            Credential("", "", code)
                        } else Credential(entry.username, entry.password)
                    } else {
                        val saved = connections.bitwarden.singleOrNull { it.account.providerIdentity() == choice.sourceId } ?: error("Source unavailable")
                        check(connections.canSearch(saved) && bitwardenSearchRevision(saved) == choice.hash) { "Source changed" }
                        val view = bitwarden.inspectCached(saved.account, saved.snapshot)
                        check(saved.matchesSearchView(view))
                        val cipher = view.ciphers.singleOrNull { it.id == choice.entryId && matches(it) } ?: error("Account unavailable")
                        Credential(cipher.values.getValue("username"), cipher.values.getValue("password"))
                    }
                }, publish = { credential ->
                    synchronized(monitor) {
                        checkCurrent()
                        check(choice.native?.current?.invoke() != false)
                        val fields = checkNotNull(mode).fields
                        finish(buildJsonObject {
                            if ("username" in fields) put("username", credential.username)
                            if ("password" in fields) put("password", credential.password)
                            if ("otp" in fields) put("otp", checkNotNull(credential.otp))
                        })
                    }
                })
            } catch (_: PasskeyPasswordRejectedException) {
                synchronized(monitor) { if (active.get()) mutable.value = mutable.value.copy(phase = CredentialConfirmationPhase.VERIFY, passwordRejected = true) }
            } catch (_: Exception) { close() }
        }
    }
    private suspend fun saveConfirmed(choice: Choice, proof: String, proposal: BrowserLoginAction.Save) {
        var original: VaultEntry? = null
        vault.executeCredentialSourceRead(generation, proof, ::checkCurrent, read = { entries, _, _, revision ->
            check(reviewedRevision == revision)
            if (choice.entryId == newId) {
                check(entries.none { it.username == proposal.username && matches(it) })
                null
            } else {
                val entry = entries.single { it.id == choice.entryId && matches(it) }
                check(fingerprint(entry) == choice.hash && (proposal.username == null || proposal.username == entry.username))
                entry
            }
        }, publish = { original = it })
        checkCurrent()
        val previous = original
        val value = if (previous == null) {
            check(choice.entryId == newId)
            VaultEntry(choice.entryId, checkNotNull(document.url.toHttpUrlOrNull()).host,
                checkNotNull(proposal.username), proposal.password, website = document.origin)
        } else previous.copy(password = proposal.password)
        vault.savePasswordProject(listOf(value), setOfNotNull(previous?.id), System.currentTimeMillis(),
            expectedEntries = listOfNotNull(previous), expectedRevision = reviewedRevision, acceptObservedCommit = true,
            accessIsCurrent = { checkCurrent(); true })
        onSaved()
        synchronized(monitor) {
            checkCurrent()
            finish(buildJsonObject { put("saved", true) })
        }
    }

    private fun finish(payload: JsonObject) {
        respond(payload)
        active.set(false)
        choices.clear()
        mutable.value = mutable.value.copy(phase = CredentialConfirmationPhase.SUCCESS, account = null)
    }

    fun refresh() { if (active.get() && (!callerCurrent() || !vault.isUnlocked || generation != vault.sessionGeneration)) close() }
    private fun checkCurrent() { check(active.get() && job.isActive && callerCurrent() && vault.isUnlocked && generation == vault.sessionGeneration) }
    private fun matches(entry: VaultEntry): Boolean = searchableLocalEntry(entry) &&
        entry.username.length in 1..4096 && entry.password.length in 1..4096 && '\u0000' !in entry.username && '\u0000' !in entry.password &&
        runCatching {
            val rules = PasswordUrlRules.read(entry.customFields)
            rules?.any { matchesLocalWebsite(it.url, it.mode) }
                ?: entry.allWebsites.any { matchesLocalWebsite(it, PasswordUrlRules.Mode.DEFAULT) }
        }.getOrDefault(false)

    // A rule can narrow an authenticated origin. It never grants access to a different origin.
    private fun matchesLocalWebsite(website: String, mode: PasswordUrlRules.Mode): Boolean {
        if (mode == PasswordUrlRules.Mode.NEVER || mode == PasswordUrlRules.Mode.REGEX) return false
        val url = (if ("://" in website) website else "https://$website").toHttpUrlOrNull() ?: return false
        val target = document.url.toHttpUrlOrNull() ?: return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.scheme != target.scheme ||
            url.host != target.host || url.port != target.port) return false
        return when (mode) {
            PasswordUrlRules.Mode.EXACT -> "://" in website && url == target
            PasswordUrlRules.Mode.STARTS_WITH -> "://" in website && target.toString().startsWith(url.toString())
            else -> true
        }
    }

    private fun matchesNativeWebsite(website: String): Boolean {
        val url = website.toHttpUrlOrNull() ?: return false
        return url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty() &&
            "https://${url.host}" + (if (url.port == 443) "" else ":${url.port}") == document.origin
    }
    private fun matches(cipher: BitwardenVaultCipher): Boolean = searchableBitwardenCipher(cipher) && cipher.type == 1 &&
        listOf(cipher.values["username"].orEmpty(), cipher.values["password"].orEmpty()).all { it.length in 1..4096 && '\u0000' !in it } &&
        cipher.uris.any { uri ->
            // Never expand regex/domain/starts-with matching to other origins; Never remains excluded.
            uri.match in setOf(null, 0, 1, 2, 3) && uri.uri.toHttpUrlOrNull()?.let { url ->
                url.username.isEmpty() && url.password.isEmpty() && url.scheme == "https" &&
                    "${url.scheme}://${url.host}" + (if (url.port == 443) "" else ":${url.port}") == document.origin &&
                    (uri.match != 3 || url.toString() == document.url.toHttpUrlOrNull()?.toString()) &&
                    (uri.match != 2 || document.url.toHttpUrlOrNull()?.toString()?.startsWith(url.toString()) == true)
            } == true
        }
    private fun fingerprint(entry: VaultEntry): String {
        val bytes = Json.encodeToString(entry).encodeToByteArray()
        return try { MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) } }
        finally { bytes.fill(0) }
    }
    override fun close() {
        val notify = synchronized(monitor) {
            val wasActive = active.getAndSet(false)
            choices.clear()
            mutable.value = CredentialConfirmationViewState(phase = if (vault.isUnlocked) CredentialConfirmationPhase.CANCELLED else CredentialConfirmationPhase.LOCKED, kind = PasskeyOperationKind.ASSERT)
            wasActive
        }
        job.cancel()
        bitwarden.lock()
        if (notify) runCatching(abort)
    }
}
