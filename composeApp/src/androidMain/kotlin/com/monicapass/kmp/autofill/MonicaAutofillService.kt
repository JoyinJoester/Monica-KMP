package com.monicapass.kmp.autofill

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillContext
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
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
        scope.launch {
            runCatching {
                val vault = AndroidVaultRuntime.get(this@MonicaAutofillService)
                if (!vault.isUnlocked) return@runCatching null
                val candidates = vault.getAll().asSequence()
                    .filter { !it.isDeleted && !it.isArchived }
                    .filter { it.matches(fields.webDomain, packageName) }
                    .take(MAX_DATASETS)
                    .toList()
                buildResponse(candidates, fields)
            }.onSuccess(callback::onSuccess).onFailure { callback.onFailure("Monica autofill unavailable") }
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val context = request.fillContexts.lastOrNull()
            ?: return callback.onFailure("Monica could not read the login form")
        val fields = context.structure.findLoginFields()
        val password = fields.passwordValue?.takeIf(String::isNotBlank)
            ?: return callback.onFailure("Password is empty")
        val username = fields.usernameValue.orEmpty()
        val packageName = context.structure.activityComponent?.packageName.orEmpty()
        scope.launch {
            runCatching {
                val vault = AndroidVaultRuntime.get(this@MonicaAutofillService)
                check(vault.isUnlocked) { "Unlock Monica before saving this password" }
                val existing = vault.getAll().firstOrNull { entry ->
                    !entry.isDeleted && entry.username == username && entry.matches(fields.webDomain, packageName)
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
                vault.saveEntry(entry, changedAtEpochMillis = now)
            }.onSuccess { callback.onSuccess() }
                .onFailure { callback.onFailure(it.message ?: "Monica could not save this password") }
        }
    }

    private fun buildResponse(entries: List<VaultEntry>, fields: LoginFields): FillResponse {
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
        val requiredIds = listOfNotNull(fields.username, fields.password).toTypedArray()
        if (fields.password != null && requiredIds.isNotEmpty()) {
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
        val usernameValue: String?,
        val passwordValue: String?,
    )

    private fun AssistStructure.findLoginFields(): LoginFields {
        var username: AutofillId? = null
        var password: AutofillId? = null
        var domain: String? = null
        var usernameValue: String? = null
        var passwordValue: String? = null
        fun visit(node: AssistStructure.ViewNode) {
            domain = domain ?: node.webDomain
            val hints = node.autofillHints.orEmpty().map(String::lowercase)
            when {
                hints.any { it in USERNAME_HINTS } -> {
                    username = username ?: node.autofillId
                    usernameValue = usernameValue ?: node.autofillValue?.takeIf(AutofillValue::isText)?.textValue?.toString()
                }
                hints.any { it in PASSWORD_HINTS } || node.inputType and 0x80 != 0 -> {
                    password = password ?: node.autofillId
                    passwordValue = passwordValue ?: node.autofillValue?.takeIf(AutofillValue::isText)?.textValue?.toString()
                }
            }
            repeat(node.childCount) { visit(node.getChildAt(it)) }
        }
        repeat(windowNodeCount) { visit(getWindowNodeAt(it).rootViewNode) }
        return LoginFields(username, password, domain, usernameValue, passwordValue)
    }

    private fun VaultEntry.matches(domain: String?, packageName: String): Boolean {
        if (appPackageName == packageName || linkedApps.any { it.packageName == packageName }) return true
        val normalizedDomain = domain?.lowercase()?.removePrefix("www.") ?: return false
        return allWebsites.any { value ->
            runCatching { URI(value).host?.lowercase()?.removePrefix("www.") }.getOrNull()
                ?.let { it == normalizedDomain || normalizedDomain.endsWith(".$it") } == true
        }
    }

    private companion object {
        const val MAX_DATASETS = 8
        val USERNAME_HINTS = setOf(View.AUTOFILL_HINT_USERNAME, View.AUTOFILL_HINT_EMAIL_ADDRESS, "email")
        val PASSWORD_HINTS = setOf(View.AUTOFILL_HINT_PASSWORD, "current-password", "new-password")
    }
}
