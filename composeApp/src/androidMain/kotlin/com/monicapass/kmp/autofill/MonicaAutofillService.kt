package com.monicapass.kmp.autofill

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.os.Build
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.platform.AutofillMatchPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

class MonicaAutofillService : AutofillService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        val context = request.fillContexts.lastOrNull() ?: return callback.onSuccess(null)
        val fields = context.structure.findLoginFields()
        if (fields.username == null && fields.password == null) return callback.onSuccess(null)
        val packageName = context.structure.activityComponent?.packageName.orEmpty()
        if (cancellationSignal.isCanceled) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val vault = AndroidVaultRuntime.get(this@MonicaAutofillService)
                val snapshot = vault.readAutofillSnapshot()
                if (snapshot == null) {
                    withContext(Dispatchers.Main.immediate) {
                        if (!cancellationSignal.isCanceled) callback.onSuccess(null)
                    }
                    return@launch
                }
                val candidates = snapshot.entries.asSequence()
                    .filter { com.monicapass.kmp.providers.searchableLocalEntry(it) }
                    .filter { AutofillMatchPolicy.matches(it, packageName, fields.webDomain, fields.webScheme) }
                    .take(MAX_DATASETS)
                    .toList()
                val native = if (packageName != this@MonicaAutofillService.packageName &&
                    NativeAutofillRequests.accepts(this@MonicaAutofillService, packageName, fields.webDomain, fields.webScheme) &&
                    vault.getProviderConnections().hasNativeAutofillSources()) {
                    NativeAutofillRequests.issue(this@MonicaAutofillService, snapshot.generation, packageName,
                        fields.webDomain, fields.webScheme, fields.username, fields.password)
                } else null
                val response = buildResponse(candidates, fields, native)
                // Publication and UI/lifecycle revocation run on the same main dispatcher.
                // No worker result can fill after lock -> unlock changed the generation.
                withContext(Dispatchers.Main.immediate) {
                    ensureActive()
                    if (!cancellationSignal.isCanceled) {
                        val published = vault.publishIfSessionCurrent(snapshot.generation) {
                            if (!cancellationSignal.isCanceled) callback.onSuccess(response)
                        }
                        if (!published && !cancellationSignal.isCanceled) callback.onSuccess(null)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    if (!cancellationSignal.isCanceled) callback.onFailure("Monica autofill unavailable")
                }
            }
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
        job.start()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val context = request.fillContexts.lastOrNull()
            ?: return callback.onFailure("Monica could not read the login form")
        val fields = context.structure.findLoginFields()
        val nativeSelected = Build.VERSION.SDK_INT >= 28 && request.datasetIds.orEmpty().any { it == NativeAutofillRequests.DATASET_ID }
        val password = fields.passwordValue?.takeIf(String::isNotBlank)
            ?: return callback.onFailure("Password is empty")
        val username = fields.usernameValue.orEmpty()
        val packageName = context.structure.activityComponent?.packageName.orEmpty()
        scope.launch {
            try {
                val vault = AndroidVaultRuntime.get(this@MonicaAutofillService)
                val snapshot = vault.readAutofillSnapshot()
                    ?: error("Unlock Monica before saving this password")
                val existing = snapshot.entries.firstOrNull { entry ->
                    com.monicapass.kmp.providers.searchableLocalEntry(entry) && entry.username == username && AutofillMatchPolicy.matches(entry, packageName, fields.webDomain, fields.webScheme)
                }
                if ((nativeSelected || existing == null) && Build.VERSION.SDK_INT >= 28 && username.length <= 4096 && password.length <= 4096 &&
                    NativeAutofillRequests.accepts(this@MonicaAutofillService, packageName, fields.webDomain, fields.webScheme) &&
                    vault.getProviderConnections().let { it.hasNativeAutofillSources() || it.bitwarden.any(it::canStageNativeLogin) }) {
                    withContext(Dispatchers.Main.immediate) {
                        if (!vault.publishIfSessionCurrent(snapshot.generation) {
                            val approval = NativeAutofillRequests.issue(this@MonicaAutofillService, snapshot.generation,
                                packageName, fields.webDomain, fields.webScheme, null, null,
                                NativeAutofillRequests.SavePayload(username, password))
                            callback.onSuccess(approval.intentSender)
                        }) callback.onFailure(getString(com.monicapass.kmp.R.string.native_autofill_unavailable))
                    }
                    return@launch
                }
                if (nativeSelected) {
                    withContext(Dispatchers.Main.immediate) { callback.onFailure(getString(com.monicapass.kmp.R.string.native_autofill_save_at_source)) }
                    return@launch
                }
                val now = System.currentTimeMillis()
                val entry = existing?.copy(
                    username = username,
                    password = password,
                    updatedAtEpochMillis = now,
                ) ?: VaultEntry(
                    id = vault.createEntryId(),
                    title = fields.webDomain?.takeIf(String::isNotBlank) ?: packageName.ifBlank { "Saved login" },
                    username = username,
                    password = password,
                    website = fields.webDomain?.takeIf(String::isNotBlank)?.let { "https://$it" }.orEmpty(),
                    appPackageName = packageName,
                    appName = packageName,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                )
                ensureActive()
                vault.saveEntry(entry, changedAtEpochMillis = now, expectedSessionGeneration = snapshot.generation)
                withContext(Dispatchers.Main.immediate) { callback.onSuccess() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.Main.immediate) { callback.onFailure("Monica could not save this password") }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildResponse(entries: List<VaultEntry>, fields: LoginFields, native: android.app.PendingIntent?): FillResponse {
        val response = FillResponse.Builder()
        entries.forEach { entry ->
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, entry.title)
            }
            val dataset = Dataset.Builder(presentation)
            fields.username?.let { dataset.setValue(it, AutofillValue.forText(entry.username), presentation) }
            fields.password?.let { dataset.setValue(it, AutofillValue.forText(entry.password), presentation) }
            response.addDataset(dataset.build())
        }
        if (native != null) {
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, getString(com.monicapass.kmp.R.string.native_autofill_choose))
            }
            val locked = Dataset.Builder(presentation).setId(NativeAutofillRequests.DATASET_ID)
            fields.username?.let { locked.setValue(it, null, presentation) }
            fields.password?.let { locked.setValue(it, null, presentation) }
            response.addDataset(locked.setAuthentication(native.intentSender).build())
        }
        val requiredIds = listOfNotNull(fields.username, fields.password).toTypedArray()
        if (fields.password != null && requiredIds.isNotEmpty() && (native == null || Build.VERSION.SDK_INT >= 28)) {
            response.setSaveInfo(
                SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_PASSWORD or SaveInfo.SAVE_DATA_TYPE_USERNAME, requiredIds)
                    .build(),
            )
        }
        return response.build()
    }

    private data class LoginFields(
        val username: AutofillId?,
        val password: AutofillId?,
        val webDomain: String?,
        val webScheme: String?,
        val usernameValue: String?,
        val passwordValue: String?,
    )

    private fun AssistStructure.findLoginFields(): LoginFields {
        var username: AutofillId? = null
        var password: AutofillId? = null
        var usernameOrigin: Pair<String?, String?>? = null
        var passwordOrigin: Pair<String?, String?>? = null
        var usernameValue: String? = null
        var passwordValue: String? = null
        data class PendingNode(
            val node: AssistStructure.ViewNode,
            val domain: String? = null,
            val scheme: String? = null,
            val depth: Int = 0,
        )
        val pending = ArrayDeque<PendingNode>()
        repeat(windowNodeCount) { pending.add(PendingNode(getWindowNodeAt(it).rootViewNode)) }
        var visited = 0
        while (pending.isNotEmpty()) {
            if (++visited > MAX_NODES) return LoginFields(null, null, null, null, null, null)
            val current = pending.removeLast()
            if (current.depth > MAX_DEPTH) return LoginFields(null, null, null, null, null, null)
            val node = current.node
            val domain = node.webDomain ?: current.domain
            val scheme = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.webScheme else null) ?: current.scheme
            val hints = node.autofillHints.orEmpty().map(String::lowercase)
            when {
                username == null && hints.any { it in USERNAME_HINTS } -> {
                    username = node.autofillId
                    usernameOrigin = domain to scheme
                    usernameValue = node.autofillValue?.takeIf(AutofillValue::isText)?.textValue?.toString()
                }
                password == null && (hints.any { it in PASSWORD_HINTS } || node.inputType and 0x80 != 0) -> {
                    password = node.autofillId
                    passwordOrigin = domain to scheme
                    passwordValue = node.autofillValue?.takeIf(AutofillValue::isText)?.textValue?.toString()
                }
            }
            if (pending.size + node.childCount > MAX_NODES) return LoginFields(null, null, null, null, null, null)
            for (index in node.childCount - 1 downTo 0) {
                pending.add(PendingNode(node.getChildAt(index), domain, scheme, current.depth + 1))
            }
        }
        if (username != null && password != null && usernameOrigin != passwordOrigin) {
            return LoginFields(null, null, null, null, null, null)
        }
        val origin = passwordOrigin ?: usernameOrigin
        return LoginFields(username, password, origin?.first, origin?.second, usernameValue, passwordValue)
    }

    private companion object {
        const val MAX_DATASETS = 8
        const val MAX_NODES = 4_096
        const val MAX_DEPTH = 128
        val USERNAME_HINTS = setOf(View.AUTOFILL_HINT_USERNAME, View.AUTOFILL_HINT_EMAIL_ADDRESS, "email")
        val PASSWORD_HINTS = setOf(View.AUTOFILL_HINT_PASSWORD, "current-password", "new-password")
    }
}
