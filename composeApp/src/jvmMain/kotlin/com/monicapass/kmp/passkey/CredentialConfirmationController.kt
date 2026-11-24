package com.monicapass.kmp.passkey

import com.monicapass.kmp.vault.PasskeyPasswordRejectedException
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal enum class CredentialConfirmationPhase { LOADING, CREATE, CHOOSE, VERIFY, PROCESSING, SUCCESS, CANCELLED, LOCKED, EXPIRED, BLOCKED, FAILED }
internal enum class CredentialTermination { CANCELLED, LOCKED, EXPIRED, BLOCKED, FAILED }
internal data class CredentialConfirmationViewState(
    val phase: CredentialConfirmationPhase = CredentialConfirmationPhase.LOADING,
    val kind: PasskeyOperationKind,
    val site: PasskeySite? = null,
    val candidates: List<PasskeyCandidate> = emptyList(),
    val account: PasskeyCandidate? = null,
    val passwordRejected: Boolean = false,
)

/** Owns one request. Public state contains no token, credential, key, response or password. */
internal class CredentialConfirmationController(
    private val engine: PortablePasskeyEngine,
    private val vault: SecureVaultService,
    parentScope: CoroutineScope,
    private val requestJson: String,
    private val kind: PasskeyOperationKind,
    private val caller: VerifiedPasskeyCaller,
    private val onResponse: (PasskeyOperationResponse) -> Unit,
    private val onAbort: (CredentialTermination) -> Unit,
    private val monotonicNanos: () -> Long = System::nanoTime,
    private val allowLocalhostDevelopment: Boolean = false,
    private val allowedCandidateIds: Set<String>? = null,
) : AutoCloseable {
    private val monitor = Any()
    private val active = AtomicBoolean(true)
    private val started = AtomicBoolean(false)
    private val receivedAt = monotonicNanos()
    private val timeoutNanos = AtomicLong(120_000_000_000L)
    private val ownerJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + ownerJob)
    private val mutableView = MutableStateFlow(CredentialConfirmationViewState(kind = kind))
    val view = mutableView.asStateFlow()
    private var pending: PendingPasskeyOperation? = null
    private val ownedCaller = caller.withLifetime {
        active.get() && !expired() && caller.isCurrent()
    }

    init { ownerJob.invokeOnCompletion { terminate(CredentialTermination.CANCELLED) } }

    fun start() {
        if (!started.compareAndSet(false, true) || !active.get()) return
        scope.launch(Dispatchers.Default) {
            try {
                val registration = if (kind == PasskeyOperationKind.CREATE) PasskeyWebAuthn.parseRegistration(requestJson) else null
                val assertion = if (kind == PasskeyOperationKind.ASSERT) PasskeyWebAuthn.parseAssertion(requestJson) else null
                timeoutNanos.set((registration?.timeoutMillis ?: checkNotNull(assertion).timeoutMillis) * 1_000_000)
                val site = caller.siteFor(registration?.rpId ?: checkNotNull(assertion).rpId, allowLocalhostDevelopment)
                synchronized(monitor) { if (active.get()) mutableView.value = mutableView.value.copy(site = site) }
                if (!ownedCaller.isCurrent()) { refreshValidity(); return@launch }
                if (!vault.isUnlocked) { terminate(CredentialTermination.LOCKED); return@launch }
                val operation = if (registration != null) engine.beginRegistration(requestJson, ownedCaller, allowLocalhostDevelopment)
                    else engine.beginAssertion(requestJson, ownedCaller, allowLocalhostDevelopment)
                val accepted = synchronized(monitor) {
                    if (!active.get() || !ownerJob.isActive) false else {
                        pending = operation
                        mutableView.value = CredentialConfirmationViewState(
                            phase = if (registration != null) CredentialConfirmationPhase.CREATE else CredentialConfirmationPhase.CHOOSE,
                            kind = kind, site = operation.site,
                            candidates = java.util.Collections.unmodifiableList(operation.candidates.filter { allowedCandidateIds == null || it.id in allowedCandidateIds }),
                            account = registration?.let { PasskeyCandidate("", it.userName, it.userDisplayName, it.rpId) },
                        )
                        true
                    }
                }
                if (!accepted) engine.cancel(operation.token)
            } catch (failure: CancellationException) { terminate(CredentialTermination.CANCELLED); throw failure }
            catch (_: Exception) { terminate(if (!vault.isUnlocked) CredentialTermination.LOCKED else CredentialTermination.BLOCKED) }
        }
    }

    fun confirmCreation() {
        val operation = synchronized(monitor) {
            if (!active.get() || mutableView.value.phase != CredentialConfirmationPhase.CREATE) null else pending
        } ?: return
        try { engine.confirmCreation(operation.token) }
        catch (_: Exception) { refreshValidity(); return }
        synchronized(monitor) {
            if (active.get() && pending === operation && mutableView.value.phase == CredentialConfirmationPhase.CREATE)
                mutableView.value = mutableView.value.copy(phase = CredentialConfirmationPhase.VERIFY)
        }
    }

    fun confirmAccount(id: String) {
        val selected = synchronized(monitor) {
            if (!active.get() || mutableView.value.phase != CredentialConfirmationPhase.CHOOSE) null
            else pending?.let { operation -> mutableView.value.candidates.singleOrNull { it.id == id }?.let { operation to it } }
        } ?: return
        val (operation, account) = selected
        try { engine.confirmAccount(operation.token, id) }
        catch (_: Exception) { refreshValidity(); return }
        synchronized(monitor) {
            if (active.get() && pending === operation && mutableView.value.phase == CredentialConfirmationPhase.CHOOSE)
                mutableView.value = mutableView.value.copy(phase = CredentialConfirmationPhase.VERIFY, account = account, candidates = emptyList())
        }
    }

    fun verifyPassword(password: String) {
        if (password.isEmpty()) return
        val operation = synchronized(monitor) {
            if (!active.get() || mutableView.value.phase != CredentialConfirmationPhase.VERIFY) null else pending?.also {
                mutableView.value = mutableView.value.copy(phase = CredentialConfirmationPhase.PROCESSING, passwordRejected = false)
            }
        } ?: return
        scope.launch(Dispatchers.Default) {
            try {
                engine.executeWithPassword(operation.token, password) { response ->
                    synchronized(monitor) {
                        check(active.get() && ownerJob.isActive && pending === operation && ownedCaller.isCurrent()) { "Confirmation is no longer active" }
                        // Callback must finish one short, guarded delivery; it must not reenter this controller.
                        onResponse(response)
                        active.set(false)
                        pending = null
                        mutableView.value = mutableView.value.copy(phase = CredentialConfirmationPhase.SUCCESS)
                    }
                }
            } catch (rejected: PasskeyPasswordRejectedException) {
                val retry = engine.isPending(operation.token)
                if (retry) synchronized(monitor) {
                    if (active.get() && pending === operation) mutableView.value = mutableView.value.copy(phase = CredentialConfirmationPhase.VERIFY, passwordRejected = true)
                } else terminate(CredentialTermination.FAILED)
            } catch (cancelled: CancellationException) { terminate(CredentialTermination.CANCELLED); throw cancelled }
            catch (_: Exception) {
                terminate(when { !vault.isUnlocked -> CredentialTermination.LOCKED; expired() -> CredentialTermination.EXPIRED; else -> CredentialTermination.FAILED })
            }
        }
    }

    /** Host calls on navigation/session changes; the UI also checks a monotonic deadline periodically. */
    fun refreshValidity() {
        if (!vault.isUnlocked && view.value.phase == CredentialConfirmationPhase.SUCCESS) {
            synchronized(monitor) { mutableView.value = CredentialConfirmationViewState(phase = CredentialConfirmationPhase.LOCKED, kind = kind) }
        }
        if (!active.get()) return
        when {
            expired() -> terminate(CredentialTermination.EXPIRED)
            !caller.isCurrent() -> terminate(CredentialTermination.CANCELLED)
            !vault.isUnlocked -> terminate(CredentialTermination.LOCKED)
            else -> {
                val operation = synchronized(monitor) { pending }
                if (operation != null && !engine.isPending(operation.token)) terminate(CredentialTermination.CANCELLED)
            }
        }
    }

    fun cancel() = terminate(CredentialTermination.CANCELLED)

    private fun expired() = monotonicNanos() - receivedAt !in 0 until timeoutNanos.get()
    private fun terminate(reason: CredentialTermination) {
        val captured = synchronized(monitor) {
            if (!active.getAndSet(false)) return
            val token = pending?.token
            pending = null
            val phase = when (reason) {
                CredentialTermination.CANCELLED -> CredentialConfirmationPhase.CANCELLED
                CredentialTermination.LOCKED -> CredentialConfirmationPhase.LOCKED
                CredentialTermination.EXPIRED -> CredentialConfirmationPhase.EXPIRED
                CredentialTermination.BLOCKED -> CredentialConfirmationPhase.BLOCKED
                CredentialTermination.FAILED -> CredentialConfirmationPhase.FAILED
            }
            mutableView.value = CredentialConfirmationViewState(phase = phase, kind = kind, site = mutableView.value.site)
            token
        }
        // Never acquire the engine monitor while holding the presentation monitor.
        captured?.let(engine::cancel)
        ownerJob.cancel()
        runCatching { onAbort(reason) }
    }

    override fun close() {
        cancel()
        ownerJob.cancel()
        synchronized(monitor) { mutableView.value = CredentialConfirmationViewState(phase = CredentialConfirmationPhase.CANCELLED, kind = kind) }
    }
}
