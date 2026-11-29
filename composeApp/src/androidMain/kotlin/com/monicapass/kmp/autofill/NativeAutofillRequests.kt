package com.monicapass.kmp.autofill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.SystemClock
import android.view.autofill.AutofillId
import com.monicapass.kmp.platform.AutofillMatchPolicy
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.providers.searchableBitwardenAccount
import java.util.UUID

internal fun ProviderConnections.hasNativeAutofillSources() =
    localKeePass.any { "keepass:${it.id}" !in pendingWrites } || localMdbx.any { it.privateWorkingCopy } ||
        bitwarden.any { eligibleAccount(it.account.providerIdentity()) }

internal fun ProviderConnections.canStageNativeLogin(saved: com.monicapass.kmp.providers.SavedBitwardenConnection) =
    !saved.account.serverDeleted && !saved.account.requiresReconciliation && saved.account.securityOperationId == null &&
        "bitwarden:${saved.account.providerIdentity()}" !in pendingWrites &&
        "bitwarden:${saved.account.providerIdentity()}" !in pendingBitwardenAccountSecurity

internal fun ProviderConnections.eligibleAccount(id: String) = bitwarden.singleOrNull { it.account.providerIdentity() == id }?.let { saved ->
    searchableBitwardenAccount(saved) && "bitwarden:$id" !in pendingWrites && "bitwarden:$id" !in pendingBitwardenAccountSecurity &&
        bitwardenOutbox.none { it.accountIdentity == id }
} == true

/** A PendingIntent contains only a random, one-use handle. The target, fields and generation
 * come from the original framework request, never from fill-in extras or UI input. */
internal object NativeAutofillRequests {
    const val DATASET_ID = "monica-native-auth"
    internal class SavePayload(username: String, password: String) {
        val username = username.toCharArray(); val password = password.toCharArray()
        fun clear() { username.fill('\u0000'); password.fill('\u0000') }
    }
    internal class Form(val generation: Long, val pkg: String, val host: String?, val scheme: String?,
        val username: AutofillId?, val password: AutofillId?, val expires: Long, val save: SavePayload?) {
        fun live() = SystemClock.elapsedRealtime() < expires
    }
    private val forms = LinkedHashMap<String, Form>()
    fun accepts(context: Context, pkg: String, host: String?, scheme: String?): Boolean {
        if (pkg.isBlank() || pkg == context.packageName) return false
        if (!AutofillMatchPolicy.isBrowser(pkg)) return host == null
        // Do not trust a sideloaded app merely because it took an available browser package name.
        val trusted = runCatching {
            val flags = context.packageManager.getApplicationInfo(pkg, 0).flags
            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }.getOrDefault(false)
        return trusted && host != null && AutofillMatchPolicy.matchesNative("https://$host", pkg, host, scheme)
    }
    fun issue(context: Context, gen: Long, pkg: String, host: String?, scheme: String?,
        username: AutofillId?, password: AutofillId?, save: SavePayload? = null): PendingIntent =
        PendingIntent.getActivity(context, 0, register(context, gen, pkg, host, scheme, username, password, save),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)

    @Synchronized internal fun register(context: Context, gen: Long, pkg: String, host: String?, scheme: String?,
        username: AutofillId?, password: AutofillId?, save: SavePayload? = null): Intent {
        val token = UUID.randomUUID().toString()
        forms.entries.removeAll { entry -> (!entry.value.live()).also { if (it) entry.value.save?.clear() } }
        while (forms.size >= 32) forms.remove(forms.keys.first())?.save?.clear()
        forms[token] = Form(gen, pkg, host, scheme, username, password, SystemClock.elapsedRealtime() + 120_000, save)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ expire(token) }, 120_000)
        return Intent(context, NativeAutofillActivity::class.java).setData(Uri.fromParts("monica-autofill", token, null))
    }
    @Synchronized private fun expire(token: String) { forms.remove(token)?.save?.clear() }
    @Synchronized fun claim(uri: Uri?): Form? =
        uri?.takeIf { it.scheme == "monica-autofill" }?.schemeSpecificPart?.let(forms::remove)?.takeIf { form -> form.live().also { if (!it) form.save?.clear() } }
}
