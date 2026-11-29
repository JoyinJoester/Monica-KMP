package com.monicapass.kmp.autofill

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.BitwardenOutbox
import com.monicapass.kmp.R
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.platform.AutofillMatchPolicy
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.coroutines.*

/** User-initiated system dataset authentication. Only this secure, non-exported activity can
 * open a registered provider. The calling app never sees a list of external-vault credentials. */
class NativeAutofillActivity : ComponentActivity() {
    private lateinit var form: NativeAutofillRequests.Form
    private val vault by lazy { AndroidVaultRuntime.get(this) }
    private lateinit var connections: ProviderConnections
    private lateinit var keepass: AndroidLocalKeePassGateway
    private lateinit var mdbx: AndroidMdbxWorkspaceGateway
    private lateinit var files: AndroidExchangeFileGateway
    private lateinit var pane: LinearLayout
    private var job: Job? = null
    private var closeSource: (() -> Unit)? = null
    private var opened: NativeLoginSource? = null
    @Volatile private var stopped = false
    private var initialized = false
    private var writing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setResult(Activity.RESULT_CANCELED)
        val claimed = NativeAutofillRequests.claim(intent.data)
        if (savedInstanceState != null || claimed == null) { finish(); return }
        form = claimed
        files = AndroidExchangeFileGateway(this)
        keepass = AndroidLocalKeePassGateway(this)
        mdbx = AndroidMdbxWorkspaceGateway(this, files, vault)
        pane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val space = (16 * resources.displayMetrics.density).toInt()
            setPadding(space, space, space, space)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
        }
        setContentView(ScrollView(this).apply { isSaveEnabled = false; addView(pane) })
        initialized = true
        lifecycleScope.launch {
            delay((form.expires - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
            revoke()
        }
        runStep {
            connections = vault.getProviderConnections()
            validate()
            sourceMenu()
        }
    }
    private fun current() = !stopped && form.live() && vault.isUnlocked && vault.sessionGeneration == form.generation
    private fun guard() { check(current()) }
    private suspend fun validate() {
        guard()
        check(NativeAutofillRequests.accepts(this, form.pkg, form.host, form.scheme))
        check(connections == vault.getProviderConnections()); guard()
    }
    private fun runStep(action: suspend () -> Unit) {
        if (job?.isActive == true || stopped) return
        job = lifecycleScope.launch {
            try { guard(); action() }
            catch (c: CancellationException) { throw c }
            catch (_: Exception) { if (!stopped) { clearSource(); header(); line(getString(R.string.native_autofill_unavailable)); button(getString(android.R.string.cancel)) { finish() } } }
        }
    }
    private fun header() {
        pane.removeAllViews()
        line(getString(if (form.save == null) R.string.native_autofill_choose else R.string.native_autofill_save_new))
        line(if (form.host != null) "https://" + form.host + " · " + form.pkg else form.pkg)
    }
    private fun line(value: String) { pane.addView(TextView(this).apply { text = value; textSize = 17f }) }
    private fun button(label: String, action: () -> Unit) {
        pane.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } })
    }
    private fun sourceMenu() {
        clearSource(); header()
        if (form.save != null) {
            line(getString(R.string.native_autofill_save_explanation))
            button("Monica") { confirmDestination("Monica") {
                val data = requireNotNull(form.save)
                val uri = targetUrl()
                val username = String(data.username)
                val snapshot = vault.readAutofillSnapshot() ?: error("Locked")
                check(snapshot.entries.none { it.username == username && AutofillMatchPolicy.matches(it, form.pkg, form.host, form.scheme) })
                val now = System.currentTimeMillis()
                vault.saveEntry(VaultEntry(vault.createEntryId(), form.host ?: form.pkg, username, String(data.password),
                    if (form.host == null) "" else uri, appPackageName = if (form.host == null) form.pkg else "",
                    createdAtEpochMillis = now, updatedAtEpochMillis = now), now, expectedSessionGeneration = form.generation)
            } }
        }
        connections.localKeePass.filter { "keepass:${it.id}" !in connections.pendingWrites }.forEach { saved ->
            button("KeePass · " + saved.name) { credentials(saved.name, false) { password ->
                val actual = keepass.source(saved.location)
                val bound = object : KeePassSource by actual {
                    override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit) =
                        actual.write(expectedRevision, previousBytes, newBytes) { ensureActive(); guard() }
                }
                val session = createNativeKeePassSession(bound)
                closeSource = session::lock
                val ws = session.open(KdbxCredentials(password))
                if (form.save != null) {
                    check(ws.writable); validate(); header(); line(getString(R.string.native_autofill_folder))
                    ws.groups.filter { it.writable && !it.recycled }.forEach { group ->
                        button(group.name) { confirmDestination(saved.name + " / " + group.name) {
                            val data = requireNotNull(form.save)
                            val username = String(data.username)
                            check(ws.entries.none { !it.recycled && it.userName == username && matches(it.url) })
                            session.createEntry(group.id, NativeKeePassEntryPatch(listOf(
                                NativeKeePassField("Title", form.host ?: form.pkg, false), NativeKeePassField("URL", targetUrl(), false),
                                NativeKeePassField("UserName", username, false), NativeKeePassField("Password", String(data.password), true)),
                                expectedRevision = ws.revision))
                        } }
                    }
                    null
                } else keepassLoginSource(saved.id, saved.name, session, ws, ::current)
            } }
        }
        if (mdbx.available) connections.localMdbx.filter { it.privateWorkingCopy }.forEach { saved ->
            button("MDBX · " + saved.name) { credentials(saved.name, false) { password ->
                val session = mdbx.session(saved.location); closeSource = session::lock
                val rev = session.open(password, null, false, false)
                check(saved.sourceIdentity == null || saved.sourceIdentity == session.sourceIdentity())
                check(session.pendingOperations().none { it.status == "UNKNOWN" })
                if (form.save != null) {
                    check(session.durableOperations && session.pendingOperations().isEmpty())
                    val folders = mutableListOf<MdbxFolder>(); val cursors = mutableSetOf<String>(); var cursor: String? = null
                    do {
                        validate()
                        val page = session.folders(cursor, rev); folders += page.items; cursor = page.cursor
                        check(folders.size <= 2048 && (cursor == null || cursors.add(cursor)))
                    } while (cursor != null)
                    val byId = folders.associateBy { it.id }
                    fun live(id: String): Boolean {
                        val visited = mutableSetOf<String>(); var next: String? = id
                        while(next != null) { val f = byId[next] ?: return false; if (f.deleted || !visited.add(f.id)) return false; next = f.parentId }
                        return true
                    }
                    validate(); header(); line(getString(R.string.native_autofill_folder))
                    folders.filter { live(it.id) }.forEach { folder ->
                        button(folder.title) { confirmDestination(saved.name + " / " + folder.title) {
                            val data = requireNotNull(form.save)
                            check(saved.sourceIdentity == session.sourceIdentity() && session.pendingOperations().isEmpty())
                            val draft = MdbxLoginDraft(form.host ?: form.pkg, String(data.username), String(data.password), targetUrl())
                            val result = session.write(rev, MdbxChange.Entry(folder = folder.id, type = "login", title = draft.title,
                                payload = MdbxLoginPayload.encode(null, draft)))
                            // The native driver has committed once; an intervening failure is never retried.
                            result.operation?.let { if (it.status == "COMMITTED") session.acknowledgeOperation(it) }
                        } }
                    }
                    null
                } else mdbxLoginSource(saved, session, rev, ::current)
            } }
        }
        connections.bitwarden.filter {
            if (form.save == null) connections.eligibleAccount(it.account.providerIdentity()) else connections.canStageNativeLogin(it)
        }.forEach { saved ->
            button("Bitwarden · " + saved.account.email) { credentials(saved.account.email, true) { password ->
                check(vault.verifyMasterPassword(password))
                validate()
                val service = JvmBitwardenVaultService(); closeSource = service::lock
                if (form.save != null) {
                    confirmDestination("Bitwarden · " + saved.account.email) {
                        val data = requireNotNull(form.save)
                        val outbox = BitwardenOutbox(service, { connections }, { next, generation ->
                            vault.saveProviderConnections(next, generation, expected = connections)
                        }, { null }, {})
                        outbox.stage(saved.account.providerIdentity(), BitwardenVaultCipherDraft(name = form.host ?: form.pkg,
                            values = mapOf("username" to String(data.username), "password" to String(data.password)),
                            uris = listOf(BitwardenVaultUri(targetUrl()))), null, true, form.generation)
                    }
                    return@credentials null
                }
                val view = service.inspectCached(saved.account, saved.snapshot)
                check(view.account.providerIdentity() == saved.account.providerIdentity() && searchableBitwardenAccount(saved.copy(account = view.account)))
                val allowed = view.ciphers.filter { it.type == 1 && searchableBitwardenCipher(it) }
                fun urls(c: BitwardenVaultCipher) = c.uris.filter { it.match == null || it.match in 0..1 }.map { it.uri }
                NativeLoginSource(ProviderSearchKind.BITWARDEN, saved.account.providerIdentity(), saved.account.email,
                    ::current, { allowed.map { LoginSummary(it.id, it.name, it.values["username"].orEmpty(), urls(it)) } },
                    { id -> allowed.singleOrNull { it.id == id }?.let { LoginValue(it.values["username"].orEmpty(), it.values["password"].orEmpty(), urls(it)).takeIf { v -> v.usable() } } })
            } }
        }
        button(getString(android.R.string.cancel)) { finish() }
    }
    private fun credentials(name: String, localPassword: Boolean, open: suspend (String) -> NativeLoginSource?) {
        header(); line(name)
        val input = EditText(this).apply {
            isSingleLine = true; isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = getString(if (localPassword) R.string.native_autofill_local_password else R.string.native_autofill_source_password)
        }
        pane.addView(input)
        button(getString(android.R.string.ok)) {
            val password = input.text.toString(); input.text.clear()
            runStep {
                validate()
                val source = open(password) ?: return@runStep
                validate(); check(source.current()); opened = source
                val choices = withContext(Dispatchers.IO) {
                    source.summaries().mapNotNull { row ->
                        val (username, urls) = source.siteFor(row) ?: return@mapNotNull null
                        if (urls.any(::matches)) LoginSummary(row.id, row.title, username, urls) else null
                    }
                }
                validate()
                items(source, choices, "")
            }
        }
        button(getString(android.R.string.cancel)) { finish() }
    }
    private fun targetUrl() = if (form.host == null) "androidapp://" + form.pkg else "https://" + form.host
    private fun confirmDestination(destination: String, write: suspend () -> Unit) {
        header(); line(getString(R.string.native_autofill_save_explanation)); line(destination)
        button(getString(R.string.native_autofill_save_new)) {
            if (!writing) runStep {
                validate(); check(hasWindowFocus() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)); writing = true
                write()
                Toast.makeText(this@NativeAutofillActivity, R.string.native_autofill_saved, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        button(getString(android.R.string.cancel)) { finish() }
    }
    private fun matches(url: String) = AutofillMatchPolicy.matchesNative(url, form.pkg, form.host, form.scheme)
    private fun items(source: NativeLoginSource, rows: List<LoginSummary>, query: String) {
        header(); line(source.name)
        val search = EditText(this).apply { isSaveEnabled = false; isSingleLine = true; setText(query); hint = getString(android.R.string.search_go) }
        pane.addView(search)
        button(getString(android.R.string.search_go)) { if (current()) items(source, rows, search.text.toString()) else finish() }
        val matching = rows.filter { it.title.contains(query, true) || it.username.contains(query, true) }
        if (matching.isEmpty()) line(getString(R.string.native_autofill_no_match))
        matching.take(50).forEach { summary ->
            button(summary.title.ifBlank { summary.username }) { runStep {
                validate(); check(opened === source && source.current())
                val value = withContext(Dispatchers.IO) { source.resolve(summary.id) }
                if (value == null || !value.usable() || !value.urls.any(::matches)) {
                    Toast.makeText(this@NativeAutofillActivity, R.string.native_autofill_no_match, Toast.LENGTH_SHORT).show()
                    return@runStep
                }
                validate()
                val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, summary.title) }
                val result = Dataset.Builder(presentation).setId(NativeAutofillRequests.DATASET_ID)
                form.username?.let { result.setValue(it, AutofillValue.forText(value.username), presentation) }
                form.password?.let { result.setValue(it, AutofillValue.forText(value.password), presentation) }
                val data = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, result.build())
                if (!vault.publishProviderAutofillIfCurrent(form.generation, connections) {
                    guard(); check(hasWindowFocus() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && source.current() && opened === source)
                    setResult(Activity.RESULT_OK, data); finish()
                }) finish()
            } }
        }
        button(getString(android.R.string.cancel)) { finish() }
    }
    private fun clearSource() { opened = null; closeSource?.invoke(); closeSource = null }
    private fun revoke() {
        stopped = true; job?.cancel(); clearSource()
        if (initialized) { form.save?.clear(); pane.removeAllViews(); connections = ProviderConnections() }
        finish()
    }
    override fun onPause() {
        revoke()
        super.onPause()
    }
}
