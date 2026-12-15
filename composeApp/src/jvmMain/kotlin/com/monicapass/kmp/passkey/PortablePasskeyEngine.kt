package com.monicapass.kmp.passkey

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.vault.PasskeyMutation
import com.monicapass.kmp.vault.PasskeyPasswordRejectedException
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** Adapters must establish identity themselves; page-supplied origins are never trusted. */
internal class VerifiedPasskeyCaller private constructor(
    val identity: String, val origin: String, val isCurrent: () -> Boolean,
    private val androidAssociation: AndroidPasskeyAssociation?, private val externalHash: ByteArray?,
) {
    constructor(identity: String, origin: String, isCurrent: () -> Boolean) : this(identity, origin, isCurrent, null, null)

    fun withLifetime(current: () -> Boolean) = VerifiedPasskeyCaller(identity, origin, current, androidAssociation, externalHash?.copyOf())

    fun siteFor(rpId: String, local: Boolean = false): PasskeySite {
        val association = androidAssociation ?: return PasskeySitePolicy.validateWebOrigin(origin, rpId, local)
        require(!local && association.site.rpId == rpId && association.site.origin == origin) { "Android association differs from this request" }
        return association.site
    }

    fun clientData(type: String, challenge: String): ByteArray {
        // Android's privileged-browser contract uses the supplied hash and a JSON
        // placeholder; the browser owns the full original clientDataJSON.
        if (externalHash != null) return "{}".toByteArray(Charsets.UTF_8)
        val data = PasskeyWebAuthn.buildClientDataJson(type, challenge, origin)
        val association = androidAssociation?.takeUnless { it.delegatedBrowser } ?: return data
        return kotlinx.serialization.json.JsonObject(
            Json.parseToJsonElement(data.toString(Charsets.UTF_8)).let { it as kotlinx.serialization.json.JsonObject } +
                ("androidPackageName" to JsonPrimitive(association.caller.packageName))
        ).toString().toByteArray(Charsets.UTF_8)
    }

    fun signingHash(clientData: ByteArray): ByteArray = externalHash?.copyOf() ?: PasskeyWebAuthn.sha256(clientData)

    companion object {
        fun android(association: AndroidPasskeyAssociation, clientDataHash: ByteArray?, current: () -> Boolean): VerifiedPasskeyCaller {
            require(if (association.delegatedBrowser) clientDataHash?.size == 32 else clientDataHash == null) {
                "Delegated browsers require the system client data hash; native apps construct their own client data"
            }
            return VerifiedPasskeyCaller("android:${association.caller.key}", association.site.origin, current, association, clientDataHash?.copyOf())
        }
    }
}
internal class PasskeyRequestToken internal constructor(internal val value: String) {
    override fun toString() = "PasskeyRequestToken(<opaque>)"
}
internal data class PasskeyCandidate(val id: String, val account: String, val displayName: String, val rpId: String,
    val sourceName: String? = null)
internal class PendingPasskeyOperation(val token: PasskeyRequestToken, val site: PasskeySite, val candidates: List<PasskeyCandidate>)
internal class PasskeyOperationResponse(val json: String, val recordId: String)
internal enum class PasskeyOperationKind { CREATE, ASSERT }

/** One owned, immutable operation; private material is fetched only inside a verified vault transaction. */
internal class PortablePasskeyEngine(
    private val vault: SecureVaultService,
    private val cryptography: PortablePasskeyCryptography = PortablePasskeyCrypto,
    private val monotonicNanos: () -> Long = System::nanoTime,
    private val wallMillis: () -> Long = System::currentTimeMillis,
) {
    private enum class State { WAITING, CONFIRMED, RUNNING, COMPLETE, CANCELLED }
    private class Candidate(val summary: PasskeyCandidate, val fingerprint: String)
    private class Operation(
        val token: PasskeyRequestToken, val caller: VerifiedPasskeyCaller, val site: PasskeySite,
        val generation: Long, val started: Long, val timeoutNanos: Long,
        val registration: PasskeyRegistrationRequest?, val assertion: PasskeyAssertionRequest?, val candidates: List<Candidate>,
        var state: State = State.WAITING, var selected: String? = null, var verificationFailures: Int = 0,
    )
    private val monitor = Any()
    private val operations = linkedMapOf<String, Operation>()
    private val json = Json { encodeDefaults = true }

    suspend fun beginRegistration(requestJson: String, caller: VerifiedPasskeyCaller, allowLocalhostDevelopment: Boolean = false): PendingPasskeyOperation =
        begin(caller, PasskeyWebAuthn.parseRegistration(requestJson), null, allowLocalhostDevelopment)

    suspend fun beginAssertion(requestJson: String, caller: VerifiedPasskeyCaller, allowLocalhostDevelopment: Boolean = false): PendingPasskeyOperation =
        begin(caller, null, PasskeyWebAuthn.parseAssertion(requestJson), allowLocalhostDevelopment)

    private suspend fun begin(caller: VerifiedPasskeyCaller, registration: PasskeyRegistrationRequest?, assertion: PasskeyAssertionRequest?, local: Boolean): PendingPasskeyOperation {
        require(registration?.authenticatorAttachment != "cross-platform") { "A roaming authenticator is required by this request" }
        require(caller.identity.isNotBlank() && caller.isCurrent()) { "Caller is no longer active" }
        val site = caller.siteFor(registration?.rpId ?: checkNotNull(assertion).rpId, local)
        val generation = vault.sessionGeneration
        val candidates = vault.inspectPasskeys(generation) { records ->
            if (assertion == null) emptyList() else records.filter { eligible(it, assertion) }.map {
                Candidate(PasskeyCandidate(it.id, it.userName, it.userDisplayName, it.rpId), fingerprint(it))
            }
        }
        val token = PasskeyRequestToken(PasskeyWebAuthn.base64Url(PasskeyWebAuthn.randomCredentialId()))
        val operation = Operation(token, caller, site, generation, monotonicNanos(),
            (registration?.timeoutMillis ?: checkNotNull(assertion).timeoutMillis) * 1_000_000,
            registration, assertion, candidates)
        synchronized(monitor) {
            operations.entries.removeAll { (_, op) -> (!active(op)).also { if (it) op.state = State.CANCELLED } }
            require(operations.size < 32) { "Too many pending credential requests" }
            checkActive(operation)
            operations[token.value] = operation
        }
        return PendingPasskeyOperation(token, site, candidates.map { it.summary })
    }

    fun confirmCreation(token: PasskeyRequestToken) = synchronized(monitor) {
        val operation = lookup(token)
        require(operation.registration != null && operation.state == State.WAITING) { "Unexpected creation confirmation" }
        checkActive(operation)
        operation.state = State.CONFIRMED
    }

    fun confirmAccount(token: PasskeyRequestToken, candidateId: String) = synchronized(monitor) {
        val operation = lookup(token)
        require(operation.assertion != null && operation.state == State.WAITING && operation.candidates.any { it.summary.id == candidateId }) {
            "Account was not offered for this request"
        }
        checkActive(operation)
        operation.selected = candidateId
        operation.state = State.CONFIRMED
    }

    fun cancel(token: PasskeyRequestToken) = synchronized(monitor) {
        operations.remove(token.value)?.state = State.CANCELLED
    }

    fun cancelAll() = synchronized(monitor) { operations.values.forEach { it.state = State.CANCELLED }; operations.clear() }

    fun isPending(token: PasskeyRequestToken): Boolean = synchronized(monitor) {
        val operation = operations[token.value] ?: return@synchronized false
        if (active(operation)) true else { operation.state = State.CANCELLED; operations.remove(token.value); false }
    }

    /** Verification cannot be supplied as a boolean. Password proof and signing run on a worker. */
    suspend fun executeWithPassword(token: PasskeyRequestToken, password: String, publish: (PasskeyOperationResponse) -> Unit) = withContext(Dispatchers.Default) {
        val executionContext = currentCoroutineContext()
        val operation = synchronized(monitor) {
            lookup(token).also { checkActive(it); require(it.state == State.CONFIRMED) { "Explicit confirmation is required" }; it.state = State.RUNNING }
        }
        var retryAllowed = false
        var privateOperationStarted = false
        try {
            vault.executePasskeyOperation(operation.generation, password, wallMillis(),
                checkActive = { synchronized(monitor) { checkActive(operation) } },
                operate = { records ->
                    privateOperationStarted = true
                    operation.registration?.let { register(operation, it, records) }
                        ?: assert(operation, checkNotNull(operation.assertion), records)
                },
                publish = { response -> synchronized(monitor) {
                    executionContext.ensureActive()
                    checkActive(operation)
                    // Cancellation and delivery have one linearization point; callback must be short.
                    operation.state = State.COMPLETE
                    operations.remove(token.value)
                    publish(response)
                } })
        } catch (rejected: PasskeyPasswordRejectedException) {
            synchronized(monitor) {
                if (!privateOperationStarted && active(operation) && ++operation.verificationFailures < 5) {
                    operation.state = State.CONFIRMED
                    retryAllowed = true
                }
            }
            throw rejected
        } finally {
            synchronized(monitor) {
                if (!retryAllowed) { operations.remove(token.value); if (operation.state != State.COMPLETE) operation.state = State.CANCELLED }
            }
        }
    }

    private fun register(operation: Operation, request: PasskeyRegistrationRequest, records: List<VaultPasskey>): PasskeyMutation<PasskeyOperationResponse> {
        require(records.none { it.rpId == request.rpId && canonicalId(it.credentialId) in request.excludedCredentialIds }) { "An excluded credential already exists" }
        val credentialBytes = PasskeyWebAuthn.randomCredentialId()
        val credentialId = PasskeyWebAuthn.base64Url(credentialBytes)
        require(records.none { canonicalId(it.credentialId) == credentialId }) { "Credential ID collision" }
        val algorithm = PortablePasskeyCrypto.select(request.algorithms, PasskeyStorage.LOCAL)
        val material = cryptography.generate(algorithm)
        val now = wallMillis()
        val record = VaultPasskey(id = UUID.randomUUID().toString(), credentialId = credentialId, rpId = request.rpId,
            rpName = request.rpName, userId = request.userIdText, userName = request.userName, userDisplayName = request.userDisplayName,
            publicKey = material.publicSpki, privateKeyReference = "", privateKeyPkcs8 = material.privatePkcs8,
            publicKeyAlgorithm = algorithm, passkeyMode = VaultPasskey.softwareMode(algorithm), isBackupEligible = true, isBackedUp = false,
            createdAtEpochMillis = now, lastUsedAtEpochMillis = now, isDiscoverable = request.discoverable,
            isUserVerificationRequired = true, signCount = 0)
        cryptography.validate(record)
        val clientData = operation.caller.clientData("webauthn.create", request.challengeText)
        val authData = PasskeyWebAuthn.createAttestedAuthenticatorData(request.rpId, credentialBytes, material.cose,
            userVerified = true, backupEligible = true, backedUp = false)
        val output = buildJsonObject {
            put("id", credentialId); put("rawId", credentialId); put("type", "public-key"); put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PasskeyWebAuthn.base64Url(clientData))
                put("attestationObject", PasskeyWebAuthn.base64Url(PasskeyWebAuthn.createNoneAttestationObject(authData)))
                put("authenticatorData", PasskeyWebAuthn.base64Url(authData)); put("publicKey", material.publicSpki)
                put("publicKeyAlgorithm", algorithm); put("transports", JsonArray(listOf(JsonPrimitive("internal"))))
            })
            put("clientExtensionResults", buildJsonObject { if (request.credentialPropertiesRequested) put("credProps", buildJsonObject { put("rk", request.discoverable) }) })
        }.toString()
        return PasskeyMutation(record, PasskeyOperationResponse(output, record.id))
    }

    private fun assert(operation: Operation, request: PasskeyAssertionRequest, records: List<VaultPasskey>): PasskeyMutation<PasskeyOperationResponse> {
        val candidate = operation.candidates.single { it.summary.id == operation.selected }
        val record = records.singleOrNull { it.id == candidate.summary.id } ?: error("Selected passkey was removed")
        require(fingerprint(record) == candidate.fingerprint && eligible(record, request)) { "Selected passkey changed" }
        val clientData = operation.caller.clientData("webauthn.get", request.challengeText)
        require(record.signCount in 0L until 0xffff_ffffL) { "Invalid or exhausted WebAuthn counter" }
        val next = if (record.signCount == 0L) 0L else record.signCount + 1
        val authData = PasskeyWebAuthn.createAssertionAuthenticatorData(request.rpId, signCount = next, userVerified = true,
            backupEligible = record.isBackupEligible, backedUp = record.isBackedUp)
        val signature = cryptography.sign(record, authData + operation.caller.signingHash(clientData))
        val output = buildJsonObject {
            put("id", record.credentialId); put("rawId", record.credentialId); put("type", "public-key"); put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PasskeyWebAuthn.base64Url(clientData)); put("authenticatorData", PasskeyWebAuthn.base64Url(authData))
                put("signature", PasskeyWebAuthn.base64Url(signature)); put("userHandle", record.userId)
            }); put("clientExtensionResults", buildJsonObject { })
        }.toString()
        val updated = record.copy(useCount = if (record.useCount == Int.MAX_VALUE) Int.MAX_VALUE else record.useCount + 1,
            lastUsedAtEpochMillis = maxOf(record.lastUsedAtEpochMillis, wallMillis()), signCount = next)
        return PasskeyMutation(updated, PasskeyOperationResponse(output, record.id))
    }

    private fun eligible(record: VaultPasskey, request: PasskeyAssertionRequest): Boolean = record.rpId == request.rpId &&
        record.software && record.publicKeyAlgorithm in VaultPasskey.SOFTWARE_ALGORITHMS && record.privateKeyReference.isBlank() &&
        !record.privateKeyPkcs8.isNullOrBlank() &&
        (record.keepassDatabaseId == null && record.bitwardenVaultId == null && record.mdbxDatabaseId == null ||
            record.isBackupEligible && record.signCount == 0L && record.syncStatus == "NONE") &&
        canonicalId(record.credentialId) == record.credentialId && runCatching { PasskeyWebAuthn.decodeBase64Url(record.userId).size in 1..64 }.getOrDefault(false) &&
        (if (request.allowedCredentialIds.isEmpty()) record.isDiscoverable else canonicalId(record.credentialId) in request.allowedCredentialIds)

    private fun canonicalId(value: String) = runCatching { PasskeyWebAuthn.normalizeCredentialId(value) }.getOrNull()
    private fun fingerprint(record: VaultPasskey): String {
        // Hash material transiently; pending requests contain no credential object or private string.
        val bytes = json.encodeToString(record.copy(useCount = 0, lastUsedAtEpochMillis = 0)).toByteArray(Charsets.UTF_8)
        return try { PasskeyWebAuthn.base64Url(PasskeyWebAuthn.sha256(bytes)) } finally { bytes.fill(0) }
    }
    private fun lookup(token: PasskeyRequestToken) = operations[token.value] ?: error("Credential request is no longer active")
    private fun active(operation: Operation) = operation.state !in setOf(State.COMPLETE, State.CANCELLED) &&
        vault.isUnlocked && vault.sessionGeneration == operation.generation && operation.caller.isCurrent() &&
        monotonicNanos() - operation.started in 0 until operation.timeoutNanos
    private fun checkActive(operation: Operation) {
        if (!active(operation)) {
            operation.state = State.CANCELLED
            operations.remove(operation.token.value)
            error("Credential request expired, changed or was cancelled")
        }
    }
}
