package com.monicapass.kmp.passkey

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.*
import androidx.credentials.provider.*
import com.monicapass.kmp.platform.AndroidVaultRuntime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

/** Disabled in the manifest until real platform acceptance. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class MonicaCredentialProviderService : CredentialProviderService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class QueryOwner(val live: AtomicBoolean, @Volatile var job: Job? = null) {
        // Guarded by live. A delivered entry belongs to the system selector.
        var delivered = false
    }
    private val owners = ConcurrentHashMap<String, QueryOwner>()

    override fun onDestroy() {
        // Android unbinds the query service while its selector or confirmation can
        // still be open. The process-local lease outlives this service instance.
        cancelQueries(includeDelivered = false)
        owners.clear(); scope.cancel(); super.onDestroy()
    }

    override fun onBeginCreateCredentialRequest(request: BeginCreateCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>) {
        val responded = AtomicBoolean(false)
        query(cancellationSignal) { owner, query ->
            val live = query.live
            try {
                require(request is BeginCreatePublicKeyCredentialRequest) { "Unsupported credential type" }
                val vault = AndroidVaultRuntime.get(this)
                require(vault.isUnlocked) { "Unlock Monica before creating a passkey" }
                val generation = vault.sessionGeneration
                val executionJob = currentCoroutineContext()[Job]
                val parsed = PasskeyWebAuthn.parseRegistration(request.requestJson)
                val association = AndroidPasskeyOrigin.resolveAssociation(this, parsed.rpId, request.callingAppInfo)
                VerifiedPasskeyCaller.android(association, request.clientDataHash) { live.get() }
                ensureActiveRequest(live, cancellationSignal)
                val lease = AndroidCredentialRequestLease(association.caller, association.site, PasskeyOperationKind.CREATE,
                    request.requestJson, request.clientDataHash, generation, parsed.timeoutMillis,
                    currentGeneration = { if (vault.isUnlocked) vault.sessionGeneration else Long.MIN_VALUE })
                AndroidCredentialRuntime.requests.offer(owner, lease)
                val entry = CreateEntry.Builder(parsed.userName, activityIntent(lease)).setDescription(parsed.rpId).build()
                val response = BeginCreateCredentialResponse.Builder().addCreateEntry(entry).build()
                check(AndroidPasskeyOrigin.isStillInstalled(this, association.caller))
                val published = vault.publishIfSessionCurrent(generation) {
                    synchronized(live) {
                        ensureActiveRequest(live, cancellationSignal)
                        check(executionJob?.isActive == true && lease.isCurrent())
                        if (responded.compareAndSet(false, true)) {
                            callback.onResult(response)
                            query.delivered = true
                        }
                    }
                }
                if (!published) AndroidCredentialRuntime.requests.cancelOwner(owner)
            } catch (cancelled: CancellationException) { AndroidCredentialRuntime.requests.cancelOwner(owner); throw cancelled }
            catch (_: Exception) {
                AndroidCredentialRuntime.requests.cancelOwner(owner)
                synchronized(live) { if (live.get() && !cancellationSignal.isCanceled && responded.compareAndSet(false, true)) callback.onError(CreateCredentialUnknownException("Unable to prepare a verified passkey request")) }
            }
        }
    }

    override fun onBeginGetCredentialRequest(request: BeginGetCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>) {
        val responded = AtomicBoolean(false)
        query(cancellationSignal) { owner, query ->
            val live = query.live
            try {
                val vault = AndroidVaultRuntime.get(this)
                val generation = vault.sessionGeneration
                val executionJob = currentCoroutineContext()[Job]
                require(vault.isUnlocked) { "Vault locked" }
                require(request.beginGetCredentialOptions.size in 1..16) { "Too many credential options" }
                val entries = mutableListOf<CredentialEntry>()
                val engine = PortablePasskeyEngine(vault)
                for (option in request.beginGetCredentialOptions) {
                    if (option !is BeginGetPublicKeyCredentialOption) continue
                    ensureActiveRequest(live, cancellationSignal)
                    val parsed = PasskeyWebAuthn.parseAssertion(option.requestJson)
                    val association = AndroidPasskeyOrigin.resolveAssociation(this, parsed.rpId, request.callingAppInfo)
                    val caller = VerifiedPasskeyCaller.android(association, option.clientDataHash) {
                        live.get() && !cancellationSignal.isCanceled && vault.isUnlocked && vault.sessionGeneration == generation
                    }
                    val operation = engine.beginAssertion(option.requestJson, caller)
                    val candidates = try { operation.candidates.toList() } finally { engine.cancel(operation.token) }
                    require(entries.size + candidates.size <= 32) { "Too many matching passkeys" }
                    for (candidate in candidates) {
                        val lease = AndroidCredentialRequestLease(association.caller, association.site, PasskeyOperationKind.ASSERT,
                            option.requestJson, option.clientDataHash, generation, parsed.timeoutMillis, candidate.id,
                            currentGeneration = { if (vault.isUnlocked) vault.sessionGeneration else Long.MIN_VALUE })
                        AndroidCredentialRuntime.requests.offer(owner, lease)
                        entries += PublicKeyCredentialEntry.Builder(this, candidate.account, activityIntent(lease), option)
                            .setDisplayName(candidate.displayName.ifBlank { candidate.account })
                            .setIcon(Icon.createWithResource(this, android.R.drawable.ic_lock_lock)).build()
                    }
                    check(AndroidPasskeyOrigin.isStillInstalled(this, association.caller))
                }
                val response = BeginGetCredentialResponse.Builder().setCredentialEntries(entries).build()
                val published = vault.publishIfSessionCurrent(generation) {
                    synchronized(live) {
                        ensureActiveRequest(live, cancellationSignal)
                        check(executionJob?.isActive == true)
                        if (responded.compareAndSet(false, true)) {
                            callback.onResult(response)
                            query.delivered = true
                        }
                    }
                }
                if (!published) AndroidCredentialRuntime.requests.cancelOwner(owner)
            } catch (cancelled: CancellationException) { AndroidCredentialRuntime.requests.cancelOwner(owner); throw cancelled }
            catch (_: Exception) {
                AndroidCredentialRuntime.requests.cancelOwner(owner)
                synchronized(live) { if (live.get() && !cancellationSignal.isCanceled && responded.compareAndSet(false, true)) callback.onError(GetCredentialUnknownException("Unable to prepare a verified passkey request")) }
            }
        }
    }

    override fun onClearCredentialStateRequest(request: ProviderClearCredentialStateRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>) {
        if (cancellationSignal.isCanceled) return
        val live = AtomicBoolean(true)
        cancellationSignal.setOnCancelListener { synchronized(live) { live.set(false) } }
        cancelQueries(); AndroidCredentialRuntime.requests.cancelAll()
        synchronized(live) { if (live.get() && !cancellationSignal.isCanceled) callback.onResult(null) }
    }

    private fun query(signal: CancellationSignal, action: suspend (String, QueryOwner) -> Unit) {
        owners.entries.removeIf { it.value.job?.isCompleted == true && !AndroidCredentialRuntime.requests.hasOwner(it.key) }
        val owner = UUID.randomUUID().toString(); val live = AtomicBoolean(!signal.isCanceled)
        val owned = QueryOwner(live)
        owners[owner] = owned
        signal.setOnCancelListener {
            synchronized(live) { live.set(false); AndroidCredentialRuntime.requests.cancelOwner(owner) }
            owned.job?.cancel(); owners.remove(owner)
        }
        if (signal.isCanceled) { live.set(false); owners.remove(owner); return }
        owned.job = scope.launch {
            try { if (live.get() && !signal.isCanceled) action(owner, owned) }
            finally { if (!AndroidCredentialRuntime.requests.hasOwner(owner)) owners.remove(owner) }
        }
        if (signal.isCanceled) owned.job?.cancel()
    }

    private fun cancelQueries(includeDelivered: Boolean = true) {
        owners.forEach { (owner, query) ->
            val cancel = synchronized(query.live) {
                if (!includeDelivered && query.delivered) return@synchronized false
                query.live.set(false)
                AndroidCredentialRuntime.requests.cancelOwner(owner)
                true
            }
            if (cancel) query.job?.cancel()
        }
    }

    private fun ensureActiveRequest(live: AtomicBoolean, signal: CancellationSignal) {
        if (!live.get() || signal.isCanceled || !scope.isActive) throw CancellationException("Credential request cancelled")
    }

    private fun activityIntent(lease: AndroidCredentialRequestLease): PendingIntent {
        val target = if (lease.kind == PasskeyOperationKind.CREATE) PasskeyCreateActivity::class.java else PasskeyAuthActivity::class.java
        val intent = Intent(this, target).apply {
            action = "com.monicapass.kmp.CREDENTIAL_${lease.kind}"
            data = Uri.parse("monica-kmp-credential://request/${lease.id}")
        }
        // Unique URI and one-shot identity; mutable extras are reserved for the system
        // request. The Activity validates that whole request against the in-memory lease.
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT)
    }
}
