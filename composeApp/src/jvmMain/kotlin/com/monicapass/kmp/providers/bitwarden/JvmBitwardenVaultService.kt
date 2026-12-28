package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.send.JvmBitwardenCrypto.SymmetricKey
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

/** Native server ciphertext is retained; decrypted projections exist only in caller-owned views. */
class JvmBitwardenVaultService internal constructor(
    transport: BitwardenHttpTransport,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) : BitwardenVaultService {
    constructor() : this(JvmBitwardenHttpTransport())
    override val available: Boolean = true
    override val sendsAvailable: Boolean = true
    override val queuedWritesAvailable: Boolean = true
    private val generation = AtomicLong()
    private val publicationLock = Any()
    private val mutex = Mutex()
    private var activeGeneration = 0L
    private val snapshots = ConcurrentHashMap<String, BitwardenVaultSnapshot>()
    private val sessions = ConcurrentHashMap<String, BitwardenVaultAccount>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val reauthTargets = ConcurrentHashMap<String, BitwardenVaultAccount>()
    private class SecurityRecovery(val account: BitwardenVaultAccount, val record: BitwardenAccountSecurityRecord, val journal: BitwardenAccountSecurityJournal)
    private val securityRecoveries = ConcurrentHashMap<String, SecurityRecovery>()
    // Only opaque identity/key hashes and operation IDs survive lock, never account credentials.
    private val securityFrozen = ConcurrentHashMap<String, String>()
    private val deletedAccounts = ConcurrentHashMap.newKeySet<String>()
    private val accountProtocol = BitwardenAccountSecurityProtocol()
    private val accountExecutor = BitwardenAccountSecurityExecutor(transport, ::checkCurrent, ::freezeAccountSecurity, accountProtocol)
    // Hashes only, retained through lock so an uncertain write cannot be retried by old credentials.
    private val frozen = ConcurrentHashMap.newKeySet<String>()
    private val reauthRequired = ConcurrentHashMap.newKeySet<String>()
    private val guardedTransport = BitwardenHttpTransport { request ->
        checkCurrent()
        val response = transport.execute(request)
        try {
            checkCurrent()
            if (request.maxResponseBytes != null && response.body.size > request.maxResponseBytes)
                throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
            if (response.body.isNotEmpty() && listOf("/accounts/prelogin", "/connect/token", "/two-factor/send-email-login").any { URI(request.url).path.endsWith(it) }) {
                if (response.body.size > DOCUMENT_LIMIT) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
                val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                BitwardenWireJson.parseObject(decoder.decode(ByteBuffer.wrap(response.body)).toString(), DOCUMENT_LIMIT)
            }
            response
        } catch (failure: Throwable) { response.body.fill(0); throw failure }
    }
    private val auth = JvmBitwardenSendService(guardedTransport, nowEpochMillis = nowEpochMillis)

    /** Send uses this service's same account mutex, token cache and security revocation. */
    override suspend fun send(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot,
        command: BitwardenAccountSendCommand): BitwardenAccountSendResult = operation {
        var current = currentAccount(account)
        if (!snapshots.containsKey(fingerprint(current))) {
            if (snapshot.accountId != current.accountId || snapshot.vaultUrl != current.vaultUrl || canonicalEmail(snapshot.email) != canonicalEmail(current.email)) mismatch()
            current = retain(current, parse(snapshot.encryptedSyncJson, SYNC_LIMIT, "sync"), timestamp = snapshot.syncedAtEpochMillis).account
        }
        current = writableAccount(current)
        fun connection(value: BitwardenVaultAccount) = BitwardenSendConnection(value.vaultUrl, value.identityUrl, value.apiUrl,
            value.email, value.deviceIdentifier, value.accessToken, value.refreshToken, value.accessTokenExpiresAtEpochMillis,
            value.vaultKeyBase64, premium = (cachedRoot(value)["profile"] as? JsonObject)?.let {
                BitwardenNativeDocument.bool(it, "premium") == true || BitwardenNativeDocument.bool(it, "premiumFromOrganization") == true
            } == true)
        val before = connection(current)
        val result = when(command) {
            BitwardenAccountSendCommand.Sync -> {
                val synced = syncInternal(current)
                current = synced.account
                val sends = auth.projectSync(connection(current), cachedRoot(current))
                sends.connection to sends.items
            }
            is BitwardenAccountSendCommand.CreateText -> auth.createTextSend(before, command.draft, command.now).let { it.connection to listOf(it.item) }
            is BitwardenAccountSendCommand.CreateFile -> auth.createFileSend(before, command.draft, command.now).let { it.connection to listOf(it.item) }
            is BitwardenAccountSendCommand.Edit -> auth.editSend(before, command.expected, command.draft, command.now).let { it.connection to listOf(it.item) }
            is BitwardenAccountSendCommand.Delete -> auth.deleteSend(before, command.id) to emptyList()
        }
        checkCurrent(); currentCoroutineContext().ensureActive()
        val credentials = result.first
        val updated = current.copy(accessToken = credentials.accessToken, refreshToken = credentials.refreshToken,
            accessTokenExpiresAtEpochMillis = credentials.accessTokenExpiresAtEpochMillis)
        synchronized(publicationLock) { checkCurrent(); sessions[fingerprint(updated)] = updated }
        BitwardenAccountSendResult(updated, credentials, result.second, snapshots[fingerprint(updated)] ?: snapshot)
    }

    override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?): BitwardenVaultLoginResult = operation {
        mapLogin(auth.beginLogin(vaultUrl, email, password, captchaResponse))
    }
    override suspend fun reauthenticate(account: BitwardenVaultAccount, password: String, captchaResponse: String?): BitwardenVaultLoginResult = operation {
        val target = currentAccount(account)
        cachedRoot(target)
        mapLogin(auth.beginLogin(target.vaultUrl, target.email, password, captchaResponse), target)
    }
    override suspend fun changeAccountSecurity(account: BitwardenVaultAccount, password: String, action: BitwardenAccountSecurityAction,
        journal: BitwardenAccountSecurityJournal): BitwardenAccountSecurityOutcome = operation {
        val current = writableAccount(account)
        val baseline = cachedRoot(current)["profile"] as? JsonObject ?: invalid()
        verifyPassword(current, password)
        val (authorized, response) = request(current, "GET", "/accounts/profile")
        val profile = parseResponse(response, DOCUMENT_LIMIT, "profile")
        if (BitwardenNativeDocument.text(profile, "key") != BitwardenNativeDocument.text(baseline, "key") ||
            BitwardenNativeDocument.text(profile, "securityStamp") != BitwardenNativeDocument.text(baseline, "securityStamp")) conflict()
        accountExecutor.execute(authorized, profile, fingerprint(authorized), password, action, journal)
    }
    override suspend fun recoverAccountSecurity(account: BitwardenVaultAccount, operationId: String, password: String,
        journal: BitwardenAccountSecurityJournal, captchaResponse: String?): BitwardenVaultLoginResult = operation {
        val current = currentAccount(account)
        if (current.serverDeleted || current.securityOperationId != operationId) readOnly()
        val record = journal.load(operationId)
        if (record.id != operationId || record.accountBinding != fingerprint(current)) mismatch()
        val recovery = SecurityRecovery(current, record, journal)
        mapLogin(auth.beginLogin(current.vaultUrl, current.email, password, captchaResponse), current, recovery)
    }
    override suspend fun submitTwoFactor(pendingSessionId: String, code: String, provider: Int, remember: Boolean): BitwardenVaultLoginResult = operation {
        if (pendingSessionId !in pending) return@operation BitwardenVaultLoginResult.Failure(BitwardenVaultError.LOCKED)
        mapLogin(auth.submitTwoFactor(pendingSessionId, code, provider, remember), reauthTargets[pendingSessionId], securityRecoveries[pendingSessionId]).also {
            if (it is BitwardenVaultLoginResult.Ready) { pending.remove(pendingSessionId); reauthTargets.remove(pendingSessionId); securityRecoveries.remove(pendingSessionId) }
        }
    }
    override suspend fun requestEmailCode(pendingSessionId: String): Boolean = operation {
        pendingSessionId in pending && auth.requestEmailCode(pendingSessionId)
    }
    override fun cancelLogin(pendingSessionId: String) { pending.remove(pendingSessionId); reauthTargets.remove(pendingSessionId); securityRecoveries.remove(pendingSessionId); auth.cancel(pendingSessionId) }
    override fun lock() {
        synchronized(publicationLock) {
            generation.incrementAndGet()
            activeProtectedSteamLease?.close(); activeProtectedSteamLease = null
            pending.toList().forEach(auth::cancel)
            pending.clear(); reauthTargets.clear(); securityRecoveries.clear(); snapshots.clear(); sessions.clear()
        }
    }

    private suspend fun mapLogin(result: BitwardenLoginResult, expected: BitwardenVaultAccount? = null, securityRecovery: SecurityRecovery? = null): BitwardenVaultLoginResult {
        if (generation.get() != activeGeneration) {
            if (result is BitwardenLoginResult.ChallengeRequired) auth.cancel(result.challenge.pendingSessionId)
            throw BitwardenVaultException(BitwardenVaultError.LOCKED)
        }
        return when (result) {
            is BitwardenLoginResult.ChallengeRequired -> {
                synchronized(publicationLock) {
                    if (generation.get() != activeGeneration) { auth.cancel(result.challenge.pendingSessionId); throw BitwardenVaultException(BitwardenVaultError.LOCKED) }
                    pending += result.challenge.pendingSessionId
                    if (expected != null) reauthTargets[result.challenge.pendingSessionId] = expected
                    if (securityRecovery != null) securityRecoveries[result.challenge.pendingSessionId] = securityRecovery
                }
                BitwardenVaultLoginResult.ChallengeRequired(result.challenge)
            }
            is BitwardenLoginResult.CaptchaRequired -> BitwardenVaultLoginResult.CaptchaRequired(result.siteKey)
            is BitwardenLoginResult.Failure -> BitwardenVaultLoginResult.Failure(BitwardenVaultError.AUTHENTICATION)
            is BitwardenLoginResult.Ready -> try {
                val connection = result.connection
                val provisional = BitwardenVaultAccount("", connection.vaultUrl, connection.identityUrl, connection.apiUrl, connection.email, connection.deviceIdentifier,
                    connection.accessToken, connection.refreshToken, connection.accessTokenExpiresAtEpochMillis, connection.vaultKeyBase64,
                    passwordVerification = result.passwordVerification)
                val (authorized, response) = request(provisional, "GET", "/sync?excludeDomains=true")
                val root = parseResponse(response, SYNC_LIMIT)
                val profile = root["profile"] as? JsonObject ?: invalid()
                val id = BitwardenNativeDocument.text(profile, "id")?.takeIf(String::isNotBlank) ?: invalid()
                var account = authorized.copy(accountId = id)
                val previous = expected ?: sessions.values.firstOrNull { sameIdentity(it, account) }
                if (previous != null) {
                    if (!sameIdentity(previous, account) || !sameUserKey(previous, account)) mismatch()
                    account = account.copy(requiresReconciliation = previous.requiresReconciliation || fingerprint(previous) in frozen,
                        securityOperationId = previous.securityOperationId ?: securityFrozen[fingerprint(previous)], serverDeleted = previous.serverDeleted)
                }
                val view = retain(account, root, reauthenticated = expected != null)
                BitwardenVaultLoginResult.Ready(if (securityRecovery == null) view else finishAccountSecurityRecovery(view, root, securityRecovery))
            } catch (failure: BitwardenVaultException) {
                if (failure.error == BitwardenVaultError.LOCKED) throw failure
                BitwardenVaultLoginResult.Failure(failure.error)
            }
        }
    }
    private fun freezeAccountSecurity(account: BitwardenVaultAccount) {
        synchronized(publicationLock) {
            checkCurrent()
            val hash = fingerprint(account)
            securityFrozen[hash] = checkNotNull(account.securityOperationId)
            if (account.serverDeleted) deletedAccounts += hash
            sessions[hash] = account
        }
    }
    private suspend fun finishAccountSecurityRecovery(view: BitwardenVaultView, root: JsonObject, recovery: SecurityRecovery): BitwardenVaultView {
        val record = recovery.journal.load(recovery.record.id)
        if (record != recovery.record || record.accountBinding != fingerprint(view.account) || !sameIdentity(view.account, recovery.account) || !sameUserKey(view.account, recovery.account)) mismatch()
        val verification = view.account.passwordVerification ?: mismatch()
        fun matches(expected: BitwardenPasswordVerification) = verification.kdf == expected.kdf && verification.iterations == expected.iterations &&
            (verification.kdf != 1 || verification.memoryMb == expected.memoryMb && verification.parallelism == expected.parallelism) && verification.keyEnvelope == expected.keyEnvelope
        if (!matches(record.oldVerification) && !matches(record.nextVerification)) mismatch()
        val profile = root["profile"] as? JsonObject ?: invalid()
        if (!accountProtocol.supports(view.account, profile)) mismatch()
        if (matches(record.oldVerification) && BitwardenNativeDocument.text(profile, "securityStamp") != record.securityStamp) conflict()
        currentCoroutineContext().ensureActive(); checkCurrent()
        recovery.journal.save(record.copy(phase = BitwardenAccountSecurityPhase.RECOVERED))
        currentCoroutineContext().ensureActive(); checkCurrent()
        val restored = view.account.copy(securityOperationId = null, requiresReauthentication = false, serverDeleted = false)
        synchronized(publicationLock) {
            checkCurrent(); securityFrozen.remove(fingerprint(restored)); deletedAccounts.remove(fingerprint(restored)); sessions[fingerprint(restored)] = restored
        }
        return retain(restored, root, reauthenticated = true)
    }

    override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView = operation {
        validateEnvironment(account)
        if (snapshot.accountId != account.accountId || snapshot.vaultUrl != account.vaultUrl || canonicalEmail(snapshot.email) != canonicalEmail(account.email)) mismatch()
        val root = parse(snapshot.encryptedSyncJson, SYNC_LIMIT, "sync")
        retain(account, root, timestamp = snapshot.syncedAtEpochMillis)
    }
    override suspend fun inspectCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView = operation {
        validateEnvironment(account)
        if (snapshot.accountId != account.accountId || snapshot.vaultUrl != account.vaultUrl || canonicalEmail(snapshot.email) != canonicalEmail(account.email)) mismatch()
        retain(account, parse(snapshot.encryptedSyncJson, SYNC_LIMIT, "sync"), timestamp = snapshot.syncedAtEpochMillis, publish = false)
    }
    override suspend fun loginRequests(account: BitwardenVaultAccount) = operation { inbox(writableAccount(account)) }

    private suspend fun inbox(account: BitwardenVaultAccount): BitwardenLoginInbox {
        var result = request(account, "GET", "/auth-requests/pending")
        if (result.second.statusCode in listOf(400, 404)) {
            result.second.body.fill(0)
            result = request(result.first, "GET", "/auth-requests")
        }
        val (updated, response) = result
        requireSuccess(response)
        val root = try {
            require(response.body.size <= DOCUMENT_LIMIT)
            BitwardenWireJson.parseObject(response.body.decodeToString(throwOnInvalidSequence = true), DOCUMENT_LIMIT)
        } finally { response.body.fill(0) }
        return BitwardenLoginInbox(updated, LoginRequestProtocol.pending(root, updated, fingerprint(updated), activeGeneration, nowEpochMillis()))
    }

    override suspend fun answerLogin(account: BitwardenVaultAccount, shown: BitwardenLoginRequest, approve: Boolean,
        password: String): BitwardenVaultAccount = operation {
        val current = writableAccount(account)
        if (shown.owner != fingerprint(current) || shown.generation != activeGeneration || nowEpochMillis() >= shown.expiresAt) conflict()
        if (approve) verifyPassword(current, password)
        val fresh = inbox(current)
        if (shown !in fresh.requests) conflict()
        val body = LoginRequestProtocol.answer(shown, approve, fresh.account).toString().encodeToByteArray()
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]!!
        val valid = { job.isActive && generation.get() == shown.generation && nowEpochMillis() < shown.expiresAt }
        try {
            if (!valid()) conflict()
            val (updated, response) = requestBytes(fresh.account, "PUT", "/auth-requests/" + shown.id,
                body, "application/json", write = false, allowBodyWrite = valid)
            response.body.fill(0)
            if (!response.isSuccessful) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT)
            updated
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: BitwardenVaultException) { throw failure }
        catch (_: Exception) { throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT) }
        finally { body.fill(0) }
    }

    override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView = operation { syncInternal(currentAccount(account)) }
    override suspend fun revealProtectedCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String): BitwardenVaultCipher = operation {
        val current = currentAccount(account)
        if (current.requiresReauthentication || fingerprint(current) in reauthRequired) throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, current.copy(requiresReauthentication = true))
        val source = rawCipher(current, cipherId)
        if (!BitwardenNativeDocument.revisionMatches(expectedRevisionDate, BitwardenNativeDocument.text(source, "revisionDate"))) conflict()
        if (BitwardenNativeDocument.int(source, "reprompt") != 1 || BitwardenNativeDocument.bool(source, "viewPassword") == false) readOnly()
        verifyPassword(current, password)
        checkCurrent()
        val userKey = decodeKey(current)
        val organizations = try { BitwardenNativeDocument.organizationKeys(cachedRoot(current)["profile"] as JsonObject, userKey) }
            catch (failure: Throwable) { userKey.clear(); throw failure }
        try {
            val cipher = BitwardenNativeDocument.project(source, userKey, organizations, verifiedReprompt = true)
            if (cipher.readOnlyReason != BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED) readOnly()
            cipher
        } finally { userKey.clear(); organizations.values.forEach(SymmetricKey::clear) }
    }
    private var protectedBinding: String? = null
    private var protectedCipherId: String? = null
    private var protectedRevision: String? = null
    private var protectedAttachmentRecovery = false
    @Volatile private var activeProtectedSteamLease: BitwardenProtectedSteamLease? = null
    private fun protectedProof(account: BitwardenVaultAccount, source: JsonObject): Boolean =
        protectedBinding == fingerprint(account) && protectedCipherId == BitwardenNativeDocument.text(source, "id") &&
            (protectedAttachmentRecovery || BitwardenNativeDocument.revisionMatches(protectedRevision, BitwardenNativeDocument.text(source, "revisionDate")))

    override suspend fun performProtectedCipherOperation(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String,
        password: String, action: BitwardenProtectedAction): BitwardenProtectedResult = operation {
        val current = currentAccount(account)
        if (current.requiresReauthentication || fingerprint(current) in reauthRequired)
            throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, current.copy(requiresReauthentication = true))
        if (action !is BitwardenProtectedAction.Download && action !is BitwardenProtectedAction.RecoverAttachment &&
            action !is BitwardenProtectedAction.RecoverSteamReplacement && action != BitwardenProtectedAction.SteamGuard &&
            action != BitwardenProtectedAction.SteamOnlineSource) writableAccount(current)
        val source = rawCipher(current, cipherId)
        if (!BitwardenNativeDocument.revisionMatches(expectedRevisionDate, BitwardenNativeDocument.text(source, "revisionDate"))) conflict()
        if (BitwardenNativeDocument.int(source, "reprompt") != 1 || BitwardenNativeDocument.bool(source, "viewPassword") == false) readOnly()
        verifyPassword(current, password)
        currentCoroutineContext().ensureActive(); checkCurrent()
        val user = decodeKey(current)
        val orgs = try { BitwardenNativeDocument.organizationKeys(cachedRoot(current)["profile"] as JsonObject, user) }
            catch (failure: Throwable) { user.clear(); throw failure }
        try {
            if (BitwardenNativeDocument.project(source, user, orgs, verifiedReprompt = true).readOnlyReason != BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED) readOnly()
        } finally { user.clear(); orgs.values.forEach(SymmetricKey::clear) }
        protectedBinding = fingerprint(current); protectedCipherId = cipherId; protectedRevision = expectedRevisionDate
        protectedAttachmentRecovery = action is BitwardenProtectedAction.RecoverAttachment ||
            action is BitwardenProtectedAction.ReplaceSteamSession || action is BitwardenProtectedAction.RecoverSteamReplacement ||
            action is BitwardenProtectedAction.RestoreSteamReplacement
        try {
            when (action) {
                is BitwardenProtectedAction.Save -> {
                    if (action.draft.id != cipherId || action.draft.reprompt != 1) readOnly()
                    BitwardenProtectedResult.View(saveCipherInternal(current, action.draft, expectedRevisionDate))
                }
                BitwardenProtectedAction.Trash -> BitwardenProtectedResult.View(changeTrash(current, cipherId, expectedRevisionDate, false))
                BitwardenProtectedAction.Restore -> BitwardenProtectedResult.View(changeTrash(current, cipherId, expectedRevisionDate, true))
                is BitwardenProtectedAction.Download -> BitwardenProtectedResult.Bytes(downloadAttachmentInternal(current, cipherId, action.attachmentId))
                BitwardenProtectedAction.SteamGuard -> BitwardenProtectedResult.SteamGuard(readProtectedSteamGuard(current, source))
                BitwardenProtectedAction.SteamOnlineSource -> BitwardenProtectedResult.SteamOnlineSource(openProtectedSteamLease(current, source))
                is BitwardenProtectedAction.Upload -> BitwardenProtectedResult.View(uploadAttachmentDurablyInternal(current, cipherId, expectedRevisionDate, action.fileName, action.bytes, action.journal))
                is BitwardenProtectedAction.DeleteAttachment -> BitwardenProtectedResult.View(deleteAttachmentInternal(current, cipherId, expectedRevisionDate, action.attachmentId))
                is BitwardenProtectedAction.ReplaceSteamSession -> BitwardenProtectedResult.SteamReplacement(
                    replaceSteamSessionInternal(current, cipherId, expectedRevisionDate, action.attachmentId,
                        action.expectedMaFile, action.authenticated, action.journal))
                is BitwardenProtectedAction.RestoreSteamReplacement -> {
                    if (action.history.loadVerified(action.historyId).cipherId != cipherId) mismatch()
                    BitwardenProtectedResult.SteamReplacement(restoreSteamReplacementInternal(current,
                        action.historyId, action.history, action.journal))
                }
                is BitwardenProtectedAction.RecoverSteamReplacement -> {
                    if (action.journal.load(action.operationId).cipherId != cipherId) mismatch()
                    BitwardenProtectedResult.SteamReplacement(recoverSteamReplacementInternal(current,
                        action.operationId, action.journal, action.removeOriginal))
                }
                is BitwardenProtectedAction.RecoverAttachment -> {
                    if (action.journal.load(action.operationId).cipherId != cipherId) mismatch()
                    BitwardenProtectedResult.View(recoverAttachmentInternal(current, action.operationId, action.journal))
                }
            }
        } finally { protectedBinding = null; protectedCipherId = null; protectedRevision = null; protectedAttachmentRecovery = false }
    }

    private suspend fun readProtectedSteamMaterial(account: BitwardenVaultAccount, source: JsonObject): BitwardenProtectedSteamMaterial {
        if (account.requiresReconciliation || account.serverDeleted || account.securityOperationId != null) readOnly()
        val id = BitwardenNativeDocument.text(source, "id") ?: invalid()
        suspend fun verifyOriginal() {
            val (_, response) = request(account, "GET", "/ciphers/${safeId(id)}")
            val fresh = parseResponse(response, DOCUMENT_LIMIT, "cipher")
            if (fresh != source) conflict()
            currentCoroutineContext().ensureActive(); checkCurrent()
        }
        verifyOriginal()
        val user = decodeKey(account)
        val orgs = try { BitwardenNativeDocument.organizationKeys(cachedRoot(account)["profile"] as JsonObject, user) }
            catch (failure: Throwable) { user.clear(); throw failure }
        val cipher = try { BitwardenNativeDocument.project(source, user, orgs, verifiedReprompt = true) }
            finally { user.clear(); orgs.values.forEach(SymmetricKey::clear) }
        if (!com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(cipher)) readOnly()
        val candidates = try { com.monicapass.kmp.steam.BitwardenSteamPayload.candidates(cipher) }
            catch (_: IllegalArgumentException) { invalid() }
        if (candidates.isEmpty()) invalid()
        val named = candidates.singleOrNull()?.fileName?.trim()?.endsWith(".mafile", true) == true
        var payload: com.monicapass.kmp.exchange.SteamMaFilePayload? = null
        var attachmentId: String? = null
        var total = 0L
        for (attachment in candidates) {
            total += attachment.sizeBytes
            if (attachment.sizeBytes !in 1..(com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES.toLong() + 65) || total > 8 * 1024 * 1024)
                throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
            val bytes = downloadAttachmentInternal(account, id, attachment.id, com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
            try {
                currentCoroutineContext().ensureActive(); checkCurrent()
                val next = try {
                    com.monicapass.kmp.steam.requireUnambiguousSteamJson(bytes.decodeToString(throwOnInvalidSequence = true))
                    com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, if (named) attachment.fileName else "source.maFile")
                // Synchronous content parsing only: unrelated legacy attachments are not maFiles.
                } catch (_: Exception) { if (named) invalid() else continue }
                if (payload != null) invalid()
                payload = next; attachmentId = attachment.id
            } finally { bytes.fill(0) }
        }
        verifyOriginal()
        return BitwardenProtectedSteamMaterial(cipher, attachmentId ?: invalid(), payload ?: invalid())
    }

    private suspend fun readProtectedSteamGuard(account: BitwardenVaultAccount, source: JsonObject): BitwardenProtectedSteamGuard {
        val material = readProtectedSteamMaterial(account, source)
        val cipher = material.cipher
        val parsed = material.payload
        val seconds = nowEpochMillis() / 1000L
        if (seconds < 0) invalid()
        val otp = com.monicapass.kmp.domain.VaultAuthenticatorData(secret = "", otpType = com.monicapass.kmp.domain.VaultOtpType.STEAM,
            steamSharedSecretBase64 = parsed.sharedSecretBase64)
        val code = com.monicapass.kmp.domain.generateVaultOtp(otp, seconds)
        if (code.length != 5) invalid()
        currentCoroutineContext().ensureActive(); checkCurrent()
        return BitwardenProtectedSteamGuard(cipher.name, parsed.accountName, parsed.steamId, code, seconds / 30)
    }

    private suspend fun openProtectedSteamLease(account: BitwardenVaultAccount, source: JsonObject): BitwardenProtectedSteamLease {
        activeProtectedSteamLease?.close(); activeProtectedSteamLease = null
        val started = nowEpochMillis()
        if (started < 0 || started > Long.MAX_VALUE - BitwardenProtectedSteamLease.MAX_DURATION_MILLIS) invalid()
        val expires = started + BitwardenProtectedSteamLease.MAX_DURATION_MILLIS
        val expectedGeneration = generation.get()
        val snapshot = snapshots[fingerprint(account)]?.encryptedSyncJson ?: invalid()
        val id = BitwardenNativeDocument.text(source, "id") ?: invalid()
        val revision = BitwardenNativeDocument.text(source, "revisionDate") ?: invalid()
        val material = readProtectedSteamMaterial(account, source)
        fun eligible(): Boolean {
            val current = sessions[fingerprint(account)] ?: return false
            val clock = nowEpochMillis()
            return generation.get() == expectedGeneration && clock >= started && clock < expires &&
                current.deviceIdentifier == account.deviceIdentifier && sameIdentity(current, account) &&
                current.vaultKeyBase64 == account.vaultKeyBase64 && !current.requiresReauthentication &&
                !current.requiresReconciliation && !current.serverDeleted && current.securityOperationId == null &&
                fingerprint(account) !in reauthRequired && fingerprint(account) !in frozen &&
                snapshots[fingerprint(account)]?.encryptedSyncJson == snapshot
        }
        if (!eligible()) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
        val lease = BitwardenProtectedSteamLease(material, expires, ::eligible) { expected ->
            operation {
                if (!eligible()) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
                val current = currentAccount(account)
                if (rawCipher(current, id) != source) conflict()
                // A lease only revalidates the originally authorized read. It cannot call a write operation.
                protectedBinding = fingerprint(current); protectedCipherId = id; protectedRevision = revision
                try {
                    val fresh = readProtectedSteamMaterial(current, source)
                    if (fresh.cipher != expected.cipher || fresh.attachmentId != expected.attachmentId || fresh.payload != expected.payload) conflict()
                    if (!eligible()) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
                } finally { protectedBinding = null; protectedCipherId = null; protectedRevision = null }
            }
        }
        synchronized(publicationLock) { checkCurrent(); activeProtectedSteamLease = lease }
        return lease
    }

    private fun verifyPassword(account: BitwardenVaultAccount, password: String) {
        val verification = account.passwordVerification ?: throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
        if (password.isBlank() || !verification.keyEnvelope.startsWith("2.")) throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
        var master: ByteArray? = null
        var stretched: SymmetricKey? = null
        var unwrapped: SymmetricKey? = null
        var expected: SymmetricKey? = null
        try {
            master = when (verification.kdf) {
                0 -> JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, canonicalEmail(account.email), verification.iterations)
                1 -> JvmBitwardenCrypto.deriveMasterKeyArgon2(password, canonicalEmail(account.email), verification.iterations, verification.memoryMb, verification.parallelism)
                else -> throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
            }
            stretched = JvmBitwardenCrypto.stretchMasterKey(master)
            unwrapped = JvmBitwardenCrypto.decryptSymmetricKey(verification.keyEnvelope, stretched)
            expected = decodeKey(account)
            if (!(MessageDigest.isEqual(expected.encKey, unwrapped.encKey) and MessageDigest.isEqual(expected.macKey, unwrapped.macKey)))
                throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
        } catch (failure: BitwardenVaultException) { throw failure }
        catch (_: Exception) { throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION) }
        finally { master?.fill(0); stretched?.clear(); unwrapped?.clear(); expected?.clear() }
    }
    private suspend fun syncInternal(account: BitwardenVaultAccount): BitwardenVaultView {
        validateEnvironment(account)
        val (authorized, response) = request(account, "GET", "/sync?excludeDomains=true")
        return retain(authorized, parseResponse(response, SYNC_LIMIT))
    }

    private fun retain(account: BitwardenVaultAccount, root: JsonObject, reauthenticated: Boolean = false, timestamp: Long = nowEpochMillis(), publish: Boolean = true): BitwardenVaultView {
        checkCurrent()
        val profile = root["profile"] as? JsonObject ?: invalid()
        if (BitwardenNativeDocument.text(profile, "id") != account.accountId || canonicalEmail(BitwardenNativeDocument.text(profile, "email").orEmpty()) != canonicalEmail(account.email)) mismatch()
        snapshots[fingerprint(account)]?.let { previous ->
            val oldProfile = parse(previous.encryptedSyncJson, SYNC_LIMIT, "sync")["profile"] as? JsonObject ?: invalid()
            if (!reauthenticated) {
                if (BitwardenNativeDocument.text(oldProfile, "key") != BitwardenNativeDocument.text(profile, "key")) requireReauthentication(account, BitwardenVaultError.IDENTITY_MISMATCH)
                val stamp = BitwardenNativeDocument.text(oldProfile, "securityStamp")
                if (!stamp.isNullOrBlank() && stamp != BitwardenNativeDocument.text(profile, "securityStamp"))
                    requireReauthentication(account, BitwardenVaultError.AUTHENTICATION)
            }
        }
        // /sync can report a changed user-key envelope. The decoded contents must still authenticate
        // with the persisted account key; missing keys remain visible as unreadable placeholders.
        val rawCiphers = root["ciphers"] as? JsonArray ?: invalid()
        val ciphers = rawCiphers.map { it as? JsonObject ?: invalid() }
        val ids = ciphers.map { BitwardenNativeDocument.text(it, "id") ?: invalid() }
        if (ids.toSet().size != ids.size) invalid()
        val key = decodeKey(account)
        val organizations = try { BitwardenNativeDocument.organizationKeys(profile, key) } catch (_: Exception) { key.clear(); invalid() }
        val projected: List<BitwardenVaultCipher>
        val folders: List<BitwardenVaultFolder>
        try {
            projected = ciphers.map { BitwardenNativeDocument.project(it, key, organizations) }
            folders = (root["folders"] as? JsonArray).orEmpty().map {
                val folder = it as? JsonObject ?: invalid()
                BitwardenVaultFolder(BitwardenNativeDocument.text(folder, "id") ?: invalid(), JvmBitwardenCrypto.decryptToString(BitwardenNativeDocument.text(folder, "name"), key) ?: invalid(), BitwardenNativeDocument.text(folder, "revisionDate").orEmpty())
            }
            if (folders.map { it.id }.toSet().size != folders.size) invalid()
        } finally { key.clear(); organizations.values.forEach(SymmetricKey::clear) }
        checkCurrent()
        val fingerprint = fingerprint(account)
        val current = account.copy(
            requiresReconciliation = account.requiresReconciliation || fingerprint in frozen || sessions[fingerprint]?.requiresReconciliation == true,
            requiresReauthentication = !reauthenticated && (account.requiresReauthentication || fingerprint in reauthRequired || sessions[fingerprint]?.requiresReauthentication == true),
            securityOperationId = account.securityOperationId ?: securityFrozen[fingerprint] ?: sessions[fingerprint]?.securityOperationId,
            serverDeleted = account.serverDeleted || fingerprint in deletedAccounts || sessions[fingerprint]?.serverDeleted == true,
        )
        val snapshot = BitwardenVaultSnapshot(current.accountId, current.vaultUrl, current.email, root.toString(), timestamp)
        if (publish) synchronized(publicationLock) {
            checkCurrent()
            if (reauthenticated) reauthRequired.remove(fingerprint)
            else if (current.requiresReauthentication) reauthRequired += fingerprint
            if (current.requiresReconciliation) frozen += fingerprint
            snapshots[fingerprint] = snapshot; sessions[fingerprint] = current
        }
        return BitwardenVaultView(current, snapshot, projected, folders, current.securityOperationId == null && !current.serverDeleted && accountProtocol.supports(current, profile))
    }

    override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView = operation { saveCipherInternal(account, draft, expectedRevisionDate) }
    override suspend fun submitQueuedCipher(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher,
        beforeSend: suspend (String) -> Unit): BitwardenVaultView = operation {
        val current = writableAccount(account)
        checkOutboxOwner(current, intent)
        if (intent.wirePatch != null) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT)
        // Offline/auth failures before the checkpoint are safe to retry. Never send to a stale folder.
        val latest = syncInternal(current)
        if (intent.draft.folderId?.let { id -> latest.folders.none { it.id == id } } == true) conflict()
        intent.draft.id?.let { id ->
            val source = latest.ciphers.singleOrNull { it.id == id } ?: conflict()
            if (!source.editable || source.reprompt != 0 || source.deletedDate != null) readOnly()
            if (source.revisionDate != intent.expectedRevision) conflict()
        }
        saveCipherInternal(latest.account, intent.draft, intent.expectedRevision, beforeSend)
    }

    private suspend fun checkOutboxOwner(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher) {
        if (account.providerIdentity() != intent.accountIdentity || account.outboxKeyFingerprint() != intent.keyFingerprint) mismatch()
        if (intent.draft.reprompt != 0 || intent.draft.id == null && intent.expectedRevision != null ||
            intent.draft.id != null && intent.expectedRevision.isNullOrBlank()) readOnly()
    }

    override suspend fun reconcileQueuedCipher(account: BitwardenVaultAccount, intent: BitwardenQueuedCipher): BitwardenVaultView = operation {
        val current = currentAccount(account)
        checkOutboxOwner(current, intent)
        if (current.serverDeleted || current.securityOperationId != null || current.requiresReauthentication) readOnly()
        val wire = intent.wirePatch ?: invalid()
        val patch = BitwardenWireJson.parseObject(wire, DOCUMENT_LIMIT)
        // Every patch has fresh randomized encrypted name bytes, even if the draft's values are identical.
        if (BitwardenNativeDocument.text(patch, "name").isNullOrBlank()) invalid()
        val latest = syncInternal(current)
        val matches = (cachedRoot(latest.account)["ciphers"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter {
            !BitwardenNativeDocument.present(it, "deletedDate") &&
                (intent.draft.id == null || BitwardenNativeDocument.text(it, "id") == intent.draft.id) &&
                BitwardenNativeDocument.confirms(patch, it)
        }
        if (matches.size != 1) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT)
        val resolved = latest.copy(account = latest.account.copy(requiresReconciliation = false))
        synchronized(publicationLock) { checkCurrent(); frozen.remove(fingerprint(current)); sessions[fingerprint(current)] = resolved.account }
        resolved
    }

    private suspend fun saveCipherInternal(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft,
        expectedRevisionDate: String?, beforeSend: suspend (String) -> Unit = {}): BitwardenVaultView = run {
        val current = writableAccount(account)
        val original = draft.id?.let { fetchEditable(current, it, expectedRevisionDate, restoring = false) }
        withCipherKey(current, original ?: JsonObject(emptyMap())) { key ->
            val patch = BitwardenNativeDocument.patch(original, draft, key, Instant.ofEpochMilli(nowEpochMillis()).toString())
            beforeSend(patch.toString())
            mutation(current) {
                val (authorized, response) = request(current, if (draft.id == null) "POST" else "PUT", draft.id?.let { "/ciphers/${safeId(it)}" } ?: "/ciphers", patch, write = true)
                val returned = parseResponse(response, DOCUMENT_LIMIT, "cipher")
                val id = BitwardenNativeDocument.text(returned, "id") ?: invalid()
                if (draft.id != null && id != draft.id || !BitwardenNativeDocument.confirms(patch, returned)) invalid()
                val view = syncInternal(authorized)
                val actual = rawCipher(authorized, id)
                if (!BitwardenNativeDocument.confirms(patch, actual)) invalid()
                view
            }
        }
    }
    override suspend fun trashCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView = operation {
        changeTrash(account, cipherId, expectedRevisionDate, restore = false)
    }
    override suspend fun restoreCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView = operation {
        changeTrash(account, cipherId, expectedRevisionDate, restore = true)
    }
    private suspend fun changeTrash(account: BitwardenVaultAccount, id: String, revision: String, restore: Boolean): BitwardenVaultView {
        val current = writableAccount(account)
        val original = fetchEditable(current, id, revision, restoring = restore)
        val permissions = original["permissions"] as? JsonObject
        if (permissions != null && BitwardenNativeDocument.bool(permissions, if (restore) "restore" else "delete") == false) readOnly()
        return mutation(current) {
            val (authorized, response) = request(current, "PUT", "/ciphers/${safeId(id)}/${if (restore) "restore" else "delete"}", buildJsonObject { put("lastKnownRevisionDate", revision) }, write = true)
            requireSuccess(response)
            response.body.fill(0)
            val view = syncInternal(authorized)
            if (BitwardenNativeDocument.present(rawCipher(authorized, id), "deletedDate") == restore) invalid()
            view
        }
    }
    override suspend fun saveFolder(account: BitwardenVaultAccount, name: String, folderId: String?): BitwardenVaultView = operation {
        val current = writableAccount(account)
        require(name.isNotBlank() && name.length <= 4096)
        val source = folderId?.let { rawFolder(current, it) }
        val key = decodeKey(current)
        val patch = try { JsonObject((source.orEmpty() - setOf("id", "revisionDate", "object")) + ("name" to JsonPrimitive(JvmBitwardenCrypto.encryptString(name, key)))) } finally { key.clear() }
        mutation(current) {
            val (authorized, response) = request(current, if (folderId == null) "POST" else "PUT", folderId?.let { "/folders/${safeId(it)}" } ?: "/folders", patch, write = true)
            val returned = parseResponse(response, DOCUMENT_LIMIT, "folders")
            val id = BitwardenNativeDocument.text(returned, "id") ?: invalid()
            if (folderId != null && id != folderId || !BitwardenNativeDocument.confirms(patch, returned)) invalid()
            val view = syncInternal(authorized)
            if (!BitwardenNativeDocument.confirms(patch, rawFolder(authorized, id))) invalid()
            view
        }
    }
    override suspend fun deleteFolder(account: BitwardenVaultAccount, folderId: String): BitwardenVaultView = operation {
        val current = writableAccount(account)
        rawFolder(current, folderId)
        mutation(current) {
            val (authorized, response) = request(current, "DELETE", "/folders/${safeId(folderId)}", write = true)
            requireSuccess(response); response.body.fill(0)
            val view = syncInternal(authorized)
            if (view.folders.any { it.id == folderId }) invalid()
            view
        }
    }

    override suspend fun downloadAttachment(account: BitwardenVaultAccount, cipherId: String, attachmentId: String): ByteArray = operation { downloadAttachmentInternal(account, cipherId, attachmentId) }
    override suspend fun downloadAttachmentBounded(account: BitwardenVaultAccount, cipherId: String, attachmentId: String, maxPlaintextBytes: Int): ByteArray = operation {
        require(maxPlaintextBytes in 1..ATTACHMENT_LIMIT - 80)
        downloadAttachmentInternal(account, cipherId, attachmentId, maxPlaintextBytes)
    }
    private suspend fun downloadAttachmentInternal(account: BitwardenVaultAccount, cipherId: String, attachmentId: String, maxPlaintextBytes: Int? = null): ByteArray = run {
        val current = currentAccount(account)
        val cipher = rawCipher(current, cipherId)
        val selected = rawAttachment(cipher, attachmentId)
        withCipherKey(current, cipher) { cipherKey ->
            val (authorized, response) = request(current, "GET", "/ciphers/${safeId(cipherId)}/attachment/${safeId(attachmentId)}")
            val metadata = parseResponse(response, DOCUMENT_LIMIT, "attachments")
            if (BitwardenNativeDocument.text(metadata, "id") != attachmentId || BitwardenNativeDocument.text(selected, "key") != BitwardenNativeDocument.text(metadata, "key") || BitwardenNativeDocument.text(selected, "fileName") != BitwardenNativeDocument.text(metadata, "fileName")) mismatch()
            val attachmentKey = attachmentKey(metadata, cipherKey)
            try {
                // Binary format: type byte + IV + MAC + PKCS7 padded AES ciphertext.
                val encryptedLimit = maxPlaintextBytes?.let { it.toLong() / 16 * 16 + 65 } ?: ATTACHMENT_LIMIT.toLong()
                val expectedSize = metadata["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: invalid()
                if (expectedSize !in 65..encryptedLimit.coerceAtMost(ATTACHMENT_LIMIT.toLong()))
                    throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
                val url = transferUrl(authorized, BitwardenNativeDocument.text(metadata, "url") ?: invalid())
                val downloaded = guardedTransport.execute(BitwardenHttpRequest("GET", url, transferHeaders(authorized, url), maxResponseBytes = encryptedLimit.toInt()))
                requireSuccess(downloaded)
                try {
                    if (downloaded.body.size.toLong() != expectedSize) invalid()
                    val plaintext = decryptFile(downloaded.body, attachmentKey)
                    try {
                        if (maxPlaintextBytes != null && plaintext.size > maxPlaintextBytes) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
                        checkCurrent(); plaintext
                    } catch (failure: Throwable) { plaintext.fill(0); throw failure }
                } finally { downloaded.body.fill(0) }
            } finally { attachmentKey.clear() }
        }
    }
    override suspend fun uploadAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray): BitwardenVaultView = operation {
        val current = writableAccount(account)
        require(fileName.isNotBlank() && fileName.length <= 255 && bytes.size <= ATTACHMENT_LIMIT - 80)
        val original = fetchEditable(current, cipherId, expectedRevisionDate, restoring = false)
        withCipherKey(current, original) { cipherKey ->
            val rawKey = ByteArray(64).also(SecureRandom()::nextBytes)
            val attachmentKey = SymmetricKey(rawKey.copyOfRange(0, 32), rawKey.copyOfRange(32, 64))
            val wrapped = try { JvmBitwardenCrypto.encrypt(rawKey, cipherKey) } finally { rawKey.fill(0) }
            val ciphertext = try { JvmBitwardenCrypto.encryptFile(bytes, attachmentKey) } finally { attachmentKey.clear() }
            try {
                val encryptedName = JvmBitwardenCrypto.encryptString(fileName, cipherKey)
                mutation(current) {
                    val (authorized, response) = request(current, "POST", "/ciphers/${safeId(cipherId)}/attachment/v2", buildJsonObject {
                        put("key", wrapped); put("fileName", encryptedName); put("fileSize", ciphertext.size.toString()); put("lastKnownRevisionDate", expectedRevisionDate)
                    }, write = true)
                    val upload = parseResponse(response, DOCUMENT_LIMIT, "upload")
                    val id = stringAlias(upload, "attachmentId") ?: invalid()
                    val returned = objectAlias(upload, "cipherResponse")?.let { BitwardenNativeDocument.normalize(it, "cipher") } ?: invalid()
                    if (BitwardenNativeDocument.text(returned, "id") != cipherId) mismatch()
                    val metadata = rawAttachment(returned, id)
                    if (BitwardenNativeDocument.text(metadata, "key") != wrapped || BitwardenNativeDocument.text(metadata, "fileName") != encryptedName) invalid()
                    when (intAlias(upload, "fileUploadType")) {
                        0 -> {
                            val (boundary, multipart) = multipart(wrapped, encryptedName, ciphertext)
                            try {
                                val (_, result) = requestBytes(authorized, "POST", "/ciphers/${safeId(cipherId)}/attachment/${safeId(id)}", multipart, "multipart/form-data; boundary=$boundary", write = true)
                                requireSuccess(result); result.body.fill(0)
                            } finally { multipart.fill(0) }
                        }
                        1 -> {
                            val url = transferUrl(authorized, stringAlias(upload, "url") ?: invalid())
                            // Signed storage receives ciphertext only; no account token or vault origin headers.
                            val result = guardedTransport.execute(BitwardenHttpRequest("PUT", url, mapOf("Content-Type" to "application/octet-stream", "x-ms-blob-type" to "BlockBlob"), ciphertext))
                            requireSuccess(result); result.body.fill(0)
                        }
                        else -> invalid()
                    }
                    val view = syncInternal(authorized)
                    val final = rawAttachment(rawCipher(authorized, cipherId), id)
                    if (BitwardenNativeDocument.text(final, "key") != wrapped || BitwardenNativeDocument.text(final, "fileName") != encryptedName) invalid()
                    view
                }
            } finally { ciphertext.fill(0) }
        }
    }
    override suspend fun uploadAttachmentDurably(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray, journal: BitwardenAttachmentJournal): BitwardenVaultView = operation { uploadAttachmentDurablyInternal(account, cipherId, expectedRevisionDate, fileName, bytes, journal) }
    private suspend fun uploadAttachmentDurablyInternal(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, fileName: String, bytes: ByteArray, journal: BitwardenAttachmentJournal): BitwardenVaultView = run {
        if (!journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        val current = writableAccount(account)
        require(fileName.isNotBlank() && fileName.length <= 255 && bytes.size <= ATTACHMENT_LIMIT - 80)
        val original = fetchEditable(current, cipherId, expectedRevisionDate, restoring = false)
        withCipherKey(current, original) { cipherKey ->
            val rawKey = ByteArray(64).also(SecureRandom()::nextBytes)
            val key = SymmetricKey(rawKey.copyOfRange(0, 32), rawKey.copyOfRange(32, 64))
            val wrapped = try { JvmBitwardenCrypto.encrypt(rawKey, cipherKey) } finally { rawKey.fill(0) }
            val ciphertext = try { JvmBitwardenCrypto.encryptFile(bytes, key) } finally { key.clear() }
            try {
                val intent = BitwardenAttachmentIntent(UUID.randomUUID().toString(), fingerprint(current), cipherId,
                    expectedRevisionDate, attachmentCipherHash(original), wrapped, JvmBitwardenCrypto.encryptString(fileName, cipherKey),
                    ciphertext.size, sha256(ciphertext), cipherHashVersion = 1)
                journal.prepare(intent, ciphertext)
                currentCoroutineContext().ensureActive(); checkCurrent()
                mutation(current) { runAttachmentIntent(current, intent, ciphertext, journal, original) }
            } finally { ciphertext.fill(0) }
        }
    }

    override suspend fun recoverAttachment(account: BitwardenVaultAccount, operationId: String, journal: BitwardenAttachmentJournal): BitwardenVaultView = operation { recoverAttachmentInternal(account, operationId, journal) }
    private suspend fun recoverAttachmentInternal(account: BitwardenVaultAccount, operationId: String, journal: BitwardenAttachmentJournal): BitwardenVaultView = run {
        if (!journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        val current = currentAccount(account)
        if (current.requiresReauthentication || fingerprint(current) in reauthRequired)
            throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, current.copy(requiresReauthentication = true))
        cachedRoot(current)
        val intent = journal.load(operationId)
        validateAttachmentIntent(current, operationId, intent)
        val bytes = journal.payload(operationId)
        try {
            if (bytes.size != intent.encryptedSize || sha256(bytes) != intent.encryptedSha256) invalid()
            val (_, response) = request(current, "GET", "/ciphers/${safeId(intent.cipherId)}")
            val fresh = parseResponse(response, DOCUMENT_LIMIT, "cipher")
            if (BitwardenNativeDocument.text(fresh, "id") != intent.cipherId || attachmentCipherHash(fresh, intent.cipherHashVersion) != intent.cipherSha256) conflict()
            if (intent.phase == BitwardenAttachmentPhase.PREPARED && !BitwardenNativeDocument.revisionMatches(intent.revisionDate, BitwardenNativeDocument.text(fresh, "revisionDate"))) conflict()
            withCipherKey(current, fresh) { cipherKey ->
                // Authenticate the retained payload before any possible first transfer.
                val key = JvmBitwardenCrypto.decryptSymmetricKey(intent.encryptedKey, cipherKey)
                try { decryptFile(bytes, key).fill(0) } finally { key.clear() }
                mutation(current) { runAttachmentIntent(current, intent, bytes, journal, fresh) }
            }
        } finally { bytes.fill(0) }
    }

    private suspend fun runAttachmentIntent(account: BitwardenVaultAccount, initial: BitwardenAttachmentIntent, bytes: ByteArray, journal: BitwardenAttachmentJournal, source: JsonObject,
        releaseGate: Boolean = true, allowTransfer: Boolean = true): BitwardenVaultView {
        var intent = initial
        var authorized = account
        var allocated = source
        var storageUrl: String? = null
        suspend fun advance(phase: BitwardenAttachmentPhase, id: String? = intent.attachmentId, type: Int? = intent.uploadType) {
            currentCoroutineContext().ensureActive(); checkCurrent()
            val next = intent.copy(phase = phase, attachmentId = id, uploadType = type)
            journal.save(next)
            currentCoroutineContext().ensureActive(); checkCurrent()
            intent = next
        }
        if (intent.phase == BitwardenAttachmentPhase.PREPARED) {
            if (!allowTransfer) conflict()
            advance(BitwardenAttachmentPhase.ALLOCATING)
            val (updated, response) = request(authorized, "POST", "/ciphers/${safeId(intent.cipherId)}/attachment/v2", buildJsonObject {
                put("key", intent.encryptedKey); put("fileName", intent.encryptedName); put("fileSize", intent.encryptedSize.toString()); put("lastKnownRevisionDate", intent.revisionDate)
            }, write = true)
            authorized = updated
            val allocation = parseResponse(response, DOCUMENT_LIMIT, "upload")
            val id = stringAlias(allocation, "attachmentId") ?: invalid()
            safeId(id)
            allocated = objectAlias(allocation, "cipherResponse")?.let { BitwardenNativeDocument.normalize(it, "cipher") } ?: invalid()
            if (BitwardenNativeDocument.text(allocated, "id") != intent.cipherId || attachmentCipherHash(allocated, intent.cipherHashVersion) != intent.cipherSha256) mismatch()
            if (!matchesAttachmentIntent(intent, rawAttachment(allocated, id))) mismatch()
            val type = intAlias(allocation, "fileUploadType")?.takeIf { it in 0..1 } ?: invalid()
            storageUrl = stringAlias(allocation, "url")
            advance(BitwardenAttachmentPhase.ALLOCATED, id, type)
        }
        val candidates = (allocated["attachments"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter {
            matchesAttachmentIntent(intent, it) && (intent.attachmentId == null || BitwardenNativeDocument.text(it, "id") == intent.attachmentId)
        }
        val remote = candidates.singleOrNull() ?: conflict()
        val id = BitwardenNativeDocument.text(remote, "id") ?: invalid()
        safeId(id)
        // Only a durable ALLOCATED receipt proves this process has never started transferring.
        // Expired signed URLs are not persisted/reallocated; later recovery uses byte proof only.
        if (allowTransfer && intent.phase == BitwardenAttachmentPhase.ALLOCATED && (intent.uploadType == 0 || storageUrl != null)) {
            advance(BitwardenAttachmentPhase.UPLOADING, id)
            if (intent.uploadType == 0) {
                val (boundary, multipart) = multipart(intent.encryptedKey, intent.encryptedName, bytes)
                try {
                    val (updated, response) = requestBytes(authorized, "POST", "/ciphers/${safeId(intent.cipherId)}/attachment/$id", multipart, "multipart/form-data; boundary=$boundary", write = true)
                    authorized = updated
                    requireSuccess(response); response.body.fill(0)
                } finally { multipart.fill(0) }
            } else {
                val url = transferUrl(authorized, storageUrl ?: invalid())
                writeAttempted = true
                val response = guardedTransport.execute(BitwardenHttpRequest("PUT", url,
                    mapOf("Content-Type" to "application/octet-stream", "x-ms-blob-type" to "BlockBlob"), bytes))
                requireSuccess(response); response.body.fill(0); successfulWriteResponses++
            }
            advance(BitwardenAttachmentPhase.UPLOADED, id)
        }
        // ALLOCATING/UPLOADING never repeats a create or a content upload. A unique exact
        // encrypted-key/name/size match plus downloaded byte SHA proves this particular write.
        val (updated, response) = request(authorized, "GET", "/ciphers/${safeId(intent.cipherId)}/attachment/$id")
        authorized = updated
        val metadata = parseResponse(response, DOCUMENT_LIMIT, "attachments")
        if (BitwardenNativeDocument.text(metadata, "id") != id || !matchesAttachmentIntent(intent, metadata)) mismatch()
        val url = transferUrl(authorized, BitwardenNativeDocument.text(metadata, "url") ?: invalid())
        val downloaded = guardedTransport.execute(BitwardenHttpRequest("GET", url, transferHeaders(authorized, url), maxResponseBytes = intent.encryptedSize))
        try {
            requireSuccess(downloaded)
            if (downloaded.body.size != intent.encryptedSize || sha256(downloaded.body) != intent.encryptedSha256) conflict()
        } finally { downloaded.body.fill(0) }
        val view = syncInternal(authorized)
        if (!matchesAttachmentIntent(intent, rawAttachment(rawCipher(authorized, intent.cipherId), id))) conflict()
        advance(BitwardenAttachmentPhase.VERIFIED, id)
        currentCoroutineContext().ensureActive()
        if (!releaseGate) return view.copy(account = view.account.copy(requiresReconciliation = true))
        val reconciled = view.copy(account = view.account.copy(requiresReconciliation = false))
        synchronized(publicationLock) {
            checkCurrent(); frozen.remove(fingerprint(authorized)); sessions[fingerprint(authorized)] = reconciled.account
        }
        return reconciled
    }

    private fun validateAttachmentIntent(account: BitwardenVaultAccount, id: String, intent: BitwardenAttachmentIntent) {
        require(UUID.fromString(id).toString() == id && intent.id == id)
        if (intent.accountBinding != fingerprint(account)) mismatch()
        require(intent.cipherHashVersion in 0..1)
        safeId(intent.cipherId)
        require(intent.encryptedSize in 65..ATTACHMENT_LIMIT && intent.encryptedKey.startsWith("2.") && intent.encryptedName.startsWith("2."))
        require(listOf(intent.encryptedSha256, intent.cipherSha256).all { it.matches(Regex("[0-9a-f]{64}")) })
        if (intent.phase >= BitwardenAttachmentPhase.ALLOCATED) {
            safeId(intent.attachmentId ?: invalid()); require(intent.uploadType in 0..1)
        }
    }
    private fun matchesAttachmentIntent(intent: BitwardenAttachmentIntent, metadata: JsonObject): Boolean =
        BitwardenNativeDocument.text(metadata, "key") == intent.encryptedKey &&
            BitwardenNativeDocument.text(metadata, "fileName") == intent.encryptedName &&
            BitwardenNativeDocument.text(metadata, "size")?.toLongOrNull() == intent.encryptedSize.toLong()
    private fun attachmentCipherHash(source: JsonObject, version: Int = 1): String {
        val document = JsonObject(source - setOf("attachments", "revisionDate", "lastKnownRevisionDate"))
        val normalized = when (version) { 0 -> document; 1 -> canonicalAttachmentDocument(document); else -> invalid() }
        return sha256(normalized.toString().encodeToByteArray())
    }
    private fun canonicalAttachmentDocument(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.toSortedMap().mapValues { canonicalAttachmentDocument(it.value) })
        is JsonArray -> JsonArray(value.map(::canonicalAttachmentDocument))
        else -> value
    }
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    override suspend fun deleteAttachment(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, attachmentId: String): BitwardenVaultView = operation { deleteAttachmentInternal(account, cipherId, expectedRevisionDate, attachmentId) }
    private suspend fun deleteAttachmentInternal(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, attachmentId: String): BitwardenVaultView = run {
        val current = writableAccount(account)
        val original = fetchEditable(current, cipherId, expectedRevisionDate, restoring = false)
        rawAttachment(original, attachmentId)
        mutation(current) {
            val (authorized, response) = request(current, "DELETE", "/ciphers/${safeId(cipherId)}/attachment/${safeId(attachmentId)}", buildJsonObject { put("lastKnownRevisionDate", expectedRevisionDate) }, write = true)
            requireSuccess(response); response.body.fill(0)
            val view = syncInternal(authorized)
            if ((rawCipher(authorized, cipherId)["attachments"] as? JsonArray).orEmpty().any { BitwardenNativeDocument.text(it as JsonObject, "id") == attachmentId }) invalid()
            view
        }
    }

    override suspend fun replaceSteamSession(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String,
        attachmentId: String, expectedMaFile: String, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome = operation {
        replaceSteamSessionInternal(account, cipherId, expectedRevisionDate, attachmentId, expectedMaFile, authenticated, journal)
    }

    private suspend fun replaceSteamSessionInternal(account: BitwardenVaultAccount, cipherId: String, revision: String,
        attachmentId: String, expectedMaFile: String, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome {
        if (!journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        require(expectedMaFile.encodeToByteArray().size in 1..com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
        val current = writableAccount(account)
        if (current.deviceIdentifier != account.deviceIdentifier) mismatch()
        val baseline = rawCipher(current, cipherId)
        val original = fetchEditable(current, cipherId, revision, restoring = false)
        if (completeCipherHash(baseline) != completeCipherHash(original)) conflict()
        val projected = replacementProjection(current, original)
        // A named source identifies its sole maFile; legacy names require an unambiguous attachment.
        val selected = com.monicapass.kmp.steam.BitwardenSteamPayload.candidates(projected).singleOrNull() ?: conflict()
        if (selected.id != attachmentId) conflict()
        return withCipherKey(current, original) { parent ->
            val (oldCiphertext, oldPlaintext) = readReplacementPayload(current, original, attachmentId, parent)
            try {
                if (oldPlaintext.decodeToString(throwOnInvalidSequence = true) != expectedMaFile) conflict()
                val payload = parseReplacementMaFile(oldPlaintext)
                val bytes = if (payload.steamId.matches(Regex("7656119[0-9]{10}")))
                    com.monicapass.kmp.steam.SteamMaFileSessionUpdate.encode(payload, authenticated,
                        com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
                else com.monicapass.kmp.steam.SteamMaFileSessionUpdate.completeIdentity(payload, authenticated,
                    com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
                try {
                    replaceSteamPayload(current, original, selected, oldCiphertext, oldPlaintext, bytes,
                        authenticated.steamId, journal)
                } finally { bytes.fill(0) }
            } finally { oldCiphertext.fill(0); oldPlaintext.fill(0) }
        }
    }

    /** One coordinator for authenticated updates and exact historical payload restoration. */
    private suspend fun replaceSteamPayload(current: BitwardenVaultAccount, original: JsonObject,
        selected: BitwardenVaultAttachment, oldCiphertext: ByteArray, oldPlaintext: ByteArray, bytes: ByteArray,
        steamId: String, journal: BitwardenSteamReplacementJournal, restoredFromId: String? = null,
        restoration: BitwardenSteamRestorationBinding? = null): BitwardenSteamReplacementOutcome {
        val cipherId = BitwardenNativeDocument.text(original, "id") ?: invalid()
        val revision = BitwardenNativeDocument.text(original, "revisionDate") ?: invalid()
        val attachmentId = selected.id
        return withCipherKey(current, original) { parent ->
            val rawKey = ByteArray(64).also(SecureRandom()::nextBytes)
            val key = SymmetricKey(rawKey.copyOfRange(0, 32), rawKey.copyOfRange(32, 64))
            val wrapped = try { JvmBitwardenCrypto.encrypt(rawKey, parent) } finally { rawKey.fill(0) }
            val encrypted = try { JvmBitwardenCrypto.encryptFile(bytes, key) } finally { key.clear() }
            try {
                val id = UUID.randomUUID().toString()
                val name = selected.fileName.takeIf { it.trim().endsWith(".mafile", true) } ?: "steam.maFile"
                val upload = BitwardenAttachmentIntent(id, fingerprint(current), cipherId, revision,
                    attachmentCipherHash(original), wrapped, JvmBitwardenCrypto.encryptString(name, parent),
                    encrypted.size, sha256(encrypted), cipherHashVersion = 1)
                val record = BitwardenSteamReplacementRecord(id, fingerprint(current), cipherId, revision,
                    original.toString(), completeCipherHash(original), attachmentId, oldCiphertext.size,
                    sha256(oldCiphertext), sha256(oldPlaintext), UUID.randomUUID().toString(), steamId,
                    sha256(bytes), upload, sha256(current.deviceIdentifier.encodeToByteArray()),
                    restoredFromId = restoredFromId, restoration = restoration)
                BitwardenSteamReplacementPolicy.validate(record)
                val (_, response) = request(current, "GET", "/ciphers/${safeId(cipherId)}")
                if (!BitwardenSteamReplacementPolicy.originalMatches(record, parseResponse(response, DOCUMENT_LIMIT, "cipher"))) conflict()
                journal.prepare(record, oldCiphertext, encrypted)
                currentCoroutineContext().ensureActive(); checkCurrent()
                frozen += fingerprint(current)
                mutation(current) {
                    val nested = replacementUploadJournal(journal, record.id)
                    runAttachmentIntent(current, record.upload, encrypted, nested, original, releaseGate = false)
                    val uploaded = journal.load(record.id)
                    val view = syncInternal(current)
                    val remote = rawCipher(current, cipherId)
                    if (!BitwardenSteamReplacementPolicy.uploadedMatches(uploaded, remote)) conflict()
                    val ready = uploaded.copy(phase = BitwardenSteamReplacementPhase.READY_TO_REMOVE,
                        uploadedCipherJson = remote.toString())
                    advanceReplacement(journal, uploaded, ready)
                    finishSteamReplacement(current, ready, journal, view, removeOriginal = true)
                }
            } finally { encrypted.fill(0) }
        }
    }

    override suspend fun restoreSteamReplacement(account: BitwardenVaultAccount, historyId: String,
        history: BitwardenSteamReplacementHistory, journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome = operation {
        restoreSteamReplacementInternal(account, historyId, history, journal)
    }

    private suspend fun restoreSteamReplacementInternal(account: BitwardenVaultAccount, historyId: String,
        history: BitwardenSteamReplacementHistory, journal: BitwardenSteamReplacementJournal): BitwardenSteamReplacementOutcome {
        if (!history.available || !journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        val current = writableAccount(account)
        if (current.deviceIdentifier != account.deviceIdentifier) mismatch()
        val saved = history.loadVerified(historyId)
        BitwardenSteamReplacementPolicy.validate(saved)
        if (saved.id != historyId || saved.phase != BitwardenSteamReplacementPhase.VERIFIED ||
            saved.accountBinding != fingerprint(current) || saved.deviceBinding != sha256(current.deviceIdentifier.encodeToByteArray())) mismatch()
        val oldBytes = history.originalPayload(historyId)
        val uploadedBytes = try { history.uploadPayload(historyId) } catch (failure: Throwable) { oldBytes.fill(0); throw failure }
        try {
            return withVerifiedReplacementPayloads(current, saved, oldBytes, uploadedBytes) { historicalPlain, uploadedPlain ->
                val baseline = rawCipher(current, saved.cipherId)
                if (!BitwardenSteamReplacementPolicy.historyFinalMatches(saved, baseline)) conflict()
                val revision = BitwardenNativeDocument.text(baseline, "revisionDate") ?: invalid()
                val original = fetchEditable(current, saved.cipherId, revision, restoring = false)
                if (!BitwardenSteamReplacementPolicy.historyFinalMatches(saved, original)) conflict()
                val projected = replacementProjection(current, original)
                val selected = com.monicapass.kmp.steam.BitwardenSteamPayload.candidates(projected).singleOrNull() ?: conflict()
                if (selected.id != saved.upload.attachmentId) conflict()
                withCipherKey(current, original) { parent ->
                    val (currentEncrypted, currentPlain) = readReplacementPayload(current, original, selected.id, parent)
                    try {
                        if (sha256(currentEncrypted) != saved.upload.encryptedSha256 || sha256(currentPlain) != saved.newPlaintextSha256 ||
                            !currentPlain.contentEquals(uploadedPlain)) conflict()
                        val binding = BitwardenSteamRestorationBinding(parseReplacementMaFile(currentPlain).steamId,
                            parseReplacementMaFile(historicalPlain).steamId, restorationCipherHash(original), saved.originalPlaintextSha256)
                        if (history.loadVerified(historyId) != saved) mismatch()
                        // Exact retained bytes, including unknown maFile content and a missing identity.
                        replaceSteamPayload(current, original, selected, currentEncrypted, currentPlain, historicalPlain,
                            saved.steamId, journal, restoredFromId = historyId, restoration = binding)
                    } finally { currentEncrypted.fill(0); currentPlain.fill(0) }
                }
            }
        } finally { oldBytes.fill(0); uploadedBytes.fill(0) }
    }

    override suspend fun recoverSteamReplacement(account: BitwardenVaultAccount, operationId: String,
        journal: BitwardenSteamReplacementJournal, removeOriginal: Boolean): BitwardenSteamReplacementOutcome = operation {
        recoverSteamReplacementInternal(account, operationId, journal, removeOriginal)
    }

    private suspend fun recoverSteamReplacementInternal(account: BitwardenVaultAccount, operationId: String,
        journal: BitwardenSteamReplacementJournal, removeOriginal: Boolean): BitwardenSteamReplacementOutcome {
        if (!journal.available) throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
        val current = currentAccount(account)
        if (current.deviceIdentifier != account.deviceIdentifier) mismatch()
        if (current.requiresReauthentication || fingerprint(current) in reauthRequired)
            throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, current.copy(requiresReauthentication = true))
        if (current.securityOperationId != null || current.serverDeleted) readOnly()
        var record = journal.load(operationId)
        BitwardenSteamReplacementPolicy.validate(record)
        if (record.id != operationId || record.accountBinding != fingerprint(current) ||
            record.deviceBinding != sha256(current.deviceIdentifier.encodeToByteArray())) mismatch()
        val original = parse(record.originalCipherJson, DOCUMENT_LIMIT, "cipher")
        if (completeCipherHash(original) != record.originalCipherSha256) invalid()
        replacementProjection(current, original)
        val oldBytes = journal.originalPayload(operationId)
        val newBytes = try { journal.uploadPayload(operationId) } catch (failure: Throwable) { oldBytes.fill(0); throw failure }
        try {
            withVerifiedReplacementPayloads(current, record, oldBytes, newBytes) { _, _ -> Unit }
            frozen += fingerprint(current)
            return mutation(current) {
                val (_, response) = request(current, "GET", "/ciphers/${safeId(record.cipherId)}")
                val remote = parseResponse(response, DOCUMENT_LIMIT, "cipher")
                replacementProjection(current, remote)
                if (record.phase == BitwardenSteamReplacementPhase.UPLOADING) {
                    // Every cold reconciliation is read-only for allocation and upload, including ALLOCATED.
                    runAttachmentIntent(current, record.upload, newBytes, replacementUploadJournal(journal, operationId),
                        remote, releaseGate = false, allowTransfer = false)
                    record = journal.load(operationId)
                    val synced = rawCipher(current, record.cipherId)
                    if (!BitwardenSteamReplacementPolicy.uploadedMatches(record, synced)) conflict()
                    val ready = record.copy(phase = BitwardenSteamReplacementPhase.READY_TO_REMOVE, uploadedCipherJson = synced.toString())
                    advanceReplacement(journal, record, ready); record = ready
                }
                // A full fresh read and exact encrypted byte proof precede any continuation or release.
                val view = syncInternal(current)
                finishSteamReplacement(current, record, journal, view, removeOriginal)
            }
        } finally { oldBytes.fill(0); newBytes.fill(0) }
    }

    private suspend fun finishSteamReplacement(account: BitwardenVaultAccount, initial: BitwardenSteamReplacementRecord,
        journal: BitwardenSteamReplacementJournal, initialView: BitwardenVaultView, removeOriginal: Boolean): BitwardenSteamReplacementOutcome {
        var record = initial
        var view = initialView
        var remote = rawCipher(account, record.cipherId)
        if (record.phase == BitwardenSteamReplacementPhase.READY_TO_REMOVE) {
            if (!BitwardenSteamReplacementPolicy.uploadedMatches(record, remote)) conflict()
            verifyReplacementRemoteBytes(account, record, remote)
            if (!removeOriginal) return BitwardenSteamReplacementOutcome(view.copy(account = view.account.copy(requiresReconciliation = true)), record)
            // The old payload can change independently of attachment metadata. Never remove a
            // later value merely because its ID/key/name/size still match our retained document.
            withCipherKey(account, remote) { parent ->
                val (encrypted, plain) = readReplacementPayload(account, remote, record.originalAttachmentId, parent)
                try {
                    if (sha256(encrypted) != record.originalEncryptedSha256 || sha256(plain) != record.originalPlaintextSha256) conflict()
                } finally { encrypted.fill(0); plain.fill(0) }
            }
            val (_, predeleteResponse) = request(account, "GET", "/ciphers/${safeId(record.cipherId)}")
            remote = parseResponse(predeleteResponse, DOCUMENT_LIMIT, "cipher")
            if (!BitwardenSteamReplacementPolicy.uploadedMatches(record, remote)) conflict()
            val removing = record.copy(phase = BitwardenSteamReplacementPhase.REMOVING)
            advanceReplacement(journal, record, removing); record = removing
            // Persist REMOVING before submitting exactly one DELETE. No branch replays this phase.
            val (updated, response) = request(account, "DELETE", "/ciphers/${safeId(record.cipherId)}/attachment/${safeId(record.originalAttachmentId)}",
                buildJsonObject { put("lastKnownRevisionDate", BitwardenNativeDocument.text(remote, "revisionDate") ?: invalid()) }, write = true)
            requireSuccess(response); response.body.fill(0)
            val removed = record.copy(phase = BitwardenSteamReplacementPhase.REMOVED, removalProof = BitwardenSteamRemovalProof.ACKNOWLEDGED)
            advanceReplacement(journal, record, removed); record = removed
            view = syncInternal(updated); remote = rawCipher(updated, record.cipherId)
        }
        if (record.phase == BitwardenSteamReplacementPhase.REMOVING) {
            if (!BitwardenSteamReplacementPolicy.finalMatches(record, remote)) conflict()
            verifyReplacementRemoteBytes(account, record, remote)
            val removed = record.copy(phase = BitwardenSteamReplacementPhase.REMOVED, removalProof = BitwardenSteamRemovalProof.VERIFIED_ABSENT)
            advanceReplacement(journal, record, removed); record = removed
        }
        if (record.phase != BitwardenSteamReplacementPhase.REMOVED && record.phase != BitwardenSteamReplacementPhase.VERIFIED) conflict()
        if (!BitwardenSteamReplacementPolicy.finalMatches(record, remote)) conflict()
        verifyReplacementRemoteBytes(account, record, remote)
        // Check again after binary retrieval; ciphertext content and all other native fields must agree.
        view = syncInternal(account); remote = rawCipher(account, record.cipherId)
        if (!BitwardenSteamReplacementPolicy.finalMatches(record, remote)) conflict()
        if (record.phase != BitwardenSteamReplacementPhase.VERIFIED) {
            val verified = record.copy(phase = BitwardenSteamReplacementPhase.VERIFIED, finalCipherJson = remote.toString())
            advanceReplacement(journal, record, verified); record = verified
        }
        val released = view.copy(account = view.account.copy(requiresReconciliation = false))
        journal.complete(record, released)
        currentCoroutineContext().ensureActive(); checkCurrent()
        synchronized(publicationLock) {
            checkCurrent(); frozen.remove(fingerprint(account)); sessions[fingerprint(account)] = released.account
        }
        return BitwardenSteamReplacementOutcome(released, record)
    }

    private fun restorationCipherHash(source: JsonObject) =
        sha256(BitwardenSteamReplacementPolicy.historyComparableCipher(source).toString().encodeToByteArray())

    /** MACs, exact bytes and immutable identity rules are shared by recovery and history restore. */
    private suspend fun <T> withVerifiedReplacementPayloads(account: BitwardenVaultAccount,
        record: BitwardenSteamReplacementRecord, oldBytes: ByteArray, newBytes: ByteArray,
        block: suspend (ByteArray, ByteArray) -> T): T {
        BitwardenSteamReplacementPolicy.validate(record)
        val original = parse(record.originalCipherJson, DOCUMENT_LIMIT, "cipher")
        if (completeCipherHash(original) != record.originalCipherSha256) invalid()
        record.restoration?.let { if (restorationCipherHash(original) != it.selectedFinalCipherSha256) invalid() }
        replacementProjection(account, original)
        if (oldBytes.size != record.originalEncryptedSize || sha256(oldBytes) != record.originalEncryptedSha256 ||
            newBytes.size != record.upload.encryptedSize || sha256(newBytes) != record.upload.encryptedSha256) invalid()
        return withCipherKey(account, original) { parent ->
            val oldKey = attachmentKey(rawAttachment(original, record.originalAttachmentId), parent)
            val oldPlain = try { decryptFile(oldBytes, oldKey) } finally { oldKey.clear() }
            try {
                if (sha256(oldPlain) != record.originalPlaintextSha256) invalid()
                val oldPayload = parseReplacementMaFile(oldPlain)
                val newKey = JvmBitwardenCrypto.decryptSymmetricKey(record.upload.encryptedKey, parent)
                val newPlain = try { decryptFile(newBytes, newKey) } finally { newKey.clear() }
                try {
                    if (sha256(newPlain) != record.newPlaintextSha256) invalid()
                    val newPayload = parseReplacementMaFile(newPlain)
                    if (newPayload.sharedSecretBase64 != oldPayload.sharedSecretBase64 ||
                        newPayload.identitySecret != oldPayload.identitySecret || newPayload.deviceId != oldPayload.deviceId ||
                        newPayload.revocationCode != oldPayload.revocationCode) mismatch()
                    val restore = record.restoration
                    if (restore == null) {
                        if (newPayload.steamId != record.steamId ||
                            oldPayload.steamId.matches(Regex("7656119[0-9]{10}")) && oldPayload.steamId != record.steamId) mismatch()
                    } else if (oldPayload.steamId != restore.currentSteamId || newPayload.steamId != restore.targetSteamId) mismatch()
                    currentCoroutineContext().ensureActive(); checkCurrent()
                    block(oldPlain, newPlain)
                } finally { newPlain.fill(0) }
            } finally { oldPlain.fill(0) }
        }
    }

    private suspend fun verifyReplacementRemoteBytes(account: BitwardenVaultAccount, record: BitwardenSteamReplacementRecord, source: JsonObject) {
        replacementProjection(account, source)
        withCipherKey(account, source) { parent ->
            val (encrypted, plain) = readReplacementPayload(account, source, record.upload.attachmentId ?: invalid(), parent)
            try {
                if (sha256(encrypted) != record.upload.encryptedSha256 || sha256(plain) != record.newPlaintextSha256 ||
                    parseReplacementMaFile(plain).steamId != (record.restoration?.targetSteamId ?: record.steamId)) conflict()
            } finally { encrypted.fill(0); plain.fill(0) }
        }
    }

    private suspend fun readReplacementPayload(account: BitwardenVaultAccount, source: JsonObject, attachmentId: String,
        parent: SymmetricKey): Pair<ByteArray, ByteArray> {
        val selected = rawAttachment(source, attachmentId)
        val (authorized, response) = request(account, "GET", "/ciphers/${safeId(BitwardenNativeDocument.text(source, "id") ?: invalid())}/attachment/${safeId(attachmentId)}")
        val metadata = parseResponse(response, DOCUMENT_LIMIT, "attachments")
        if (listOf("id", "key", "fileName", "size").any { BitwardenNativeDocument.text(selected, it) != BitwardenNativeDocument.text(metadata, it) }) mismatch()
        val size = BitwardenNativeDocument.text(metadata, "size")?.toIntOrNull() ?: invalid()
        if (size !in 65..BitwardenSteamReplacementPolicy.MAX_ENCRYPTED_BYTES) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
        val key = attachmentKey(metadata, parent)
        try {
            val url = transferUrl(authorized, BitwardenNativeDocument.text(metadata, "url") ?: invalid())
            val result = guardedTransport.execute(BitwardenHttpRequest("GET", url, transferHeaders(authorized, url), maxResponseBytes = size))
            try {
                requireSuccess(result)
                if (result.body.size != size) invalid()
                val plain = decryptFile(result.body, key)
                try {
                    if (plain.size !in 1..com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
                    checkCurrent(); currentCoroutineContext().ensureActive()
                    return result.body.copyOf() to plain
                } catch (failure: Throwable) { plain.fill(0); throw failure }
            } finally { result.body.fill(0) }
        } finally { key.clear() }
    }

    private fun parseReplacementMaFile(bytes: ByteArray): com.monicapass.kmp.exchange.SteamMaFilePayload {
        require(bytes.size in 1..com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
        com.monicapass.kmp.steam.requireUnambiguousSteamJson(bytes.decodeToString(throwOnInvalidSequence = true))
        return com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "source.maFile")
    }

    private fun replacementProjection(account: BitwardenVaultAccount, source: JsonObject): BitwardenVaultCipher {
        val user = decodeKey(account)
        val orgs = try { BitwardenNativeDocument.organizationKeys(cachedRoot(account)["profile"] as JsonObject, user) }
            catch (failure: Throwable) { user.clear(); throw failure }
        try {
            val value = BitwardenNativeDocument.project(source, user, orgs, verifiedReprompt = protectedProof(account, source))
            if (!(com.monicapass.kmp.steam.BitwardenSteamPayload.readable(value) && value.editable ||
                com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(value) && value.protectedEditable) ||
                BitwardenNativeDocument.bool(source, "edit") == false) readOnly()
            return value
        } finally { user.clear(); orgs.values.forEach(SymmetricKey::clear) }
    }

    private fun completeCipherHash(source: JsonObject) = sha256(canonicalAttachmentDocument(source).toString().encodeToByteArray())
    private suspend fun advanceReplacement(journal: BitwardenSteamReplacementJournal,
        previous: BitwardenSteamReplacementRecord, next: BitwardenSteamReplacementRecord) {
        BitwardenSteamReplacementPolicy.validateAdvance(previous, next)
        currentCoroutineContext().ensureActive(); checkCurrent(); journal.save(next)
        currentCoroutineContext().ensureActive(); checkCurrent()
    }
    private fun replacementUploadJournal(journal: BitwardenSteamReplacementJournal, operationId: String) = object : BitwardenAttachmentJournal {
        override val available get() = journal.available
        override suspend fun prepare(intent: BitwardenAttachmentIntent, ciphertext: ByteArray): Unit = invalid()
        override suspend fun save(intent: BitwardenAttachmentIntent) {
            val previous = journal.load(operationId)
            advanceReplacement(journal, previous, previous.copy(upload = intent))
        }
        override suspend fun load(id: String): BitwardenAttachmentIntent {
            if (id != operationId) mismatch()
            return journal.load(id).upload
        }
        override suspend fun payload(id: String): ByteArray { load(id); return journal.uploadPayload(id) }
    }

    private var writeAttempted = false
    private var successfulWriteResponses = 0
    private suspend fun <T> mutation(account: BitwardenVaultAccount, block: suspend () -> T): T {
        writeAttempted = false
        successfulWriteResponses = 0
        try { return block() }
        catch (failure: Throwable) {
            val knownRejection = successfulWriteResponses == 0 && failure is BitwardenVaultException && failure.error in setOf(BitwardenVaultError.AUTHENTICATION, BitwardenVaultError.CONFLICT, BitwardenVaultError.READ_ONLY)
            if (writeAttempted && !knownRejection) {
                val hash = fingerprint(account); frozen += hash
                val retained = currentAccount(account).copy(requiresReconciliation = true)
                synchronized(publicationLock) { if (generation.get() == activeGeneration) sessions[hash] = retained }
                throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, retained)
            }
            throw failure
        } finally { writeAttempted = false; successfulWriteResponses = 0 }
    }
    private suspend fun fetchEditable(account: BitwardenVaultAccount, id: String, revision: String?, restoring: Boolean): JsonObject {
        val baseline = rawCipher(account, id)
        if (!BitwardenNativeDocument.revisionMatches(revision, BitwardenNativeDocument.text(baseline, "revisionDate"))) conflict()
        // Protected detail confirmation grants no edit/attachment permission, even for a GET preflight.
        if ((BitwardenNativeDocument.int(baseline, "reprompt") ?: 0) != 0 && !(BitwardenNativeDocument.int(baseline, "reprompt") == 1 && protectedProof(account, baseline)) || BitwardenNativeDocument.bool(baseline, "viewPassword") == false) readOnly()
        val (authorized, response) = request(account, "GET", "/ciphers/${safeId(id)}")
        val fresh = parseResponse(response, DOCUMENT_LIMIT, "cipher")
        if (BitwardenNativeDocument.text(fresh, "id") != id || BitwardenNativeDocument.text(fresh, "organizationId") != BitwardenNativeDocument.text(baseline, "organizationId") || BitwardenNativeDocument.text(fresh, "key") != BitwardenNativeDocument.text(baseline, "key")) mismatch()
        if (!BitwardenNativeDocument.revisionMatches(revision, BitwardenNativeDocument.text(fresh, "revisionDate"))) conflict()
        withCipherKey(authorized, fresh) { key ->
            val userKey = decodeKey(authorized)
            val root = cachedRoot(authorized)
            val orgs = BitwardenNativeDocument.organizationKeys(root["profile"] as JsonObject, userKey)
            try {
                val projected = BitwardenNativeDocument.project(fresh, userKey, orgs, verifiedReprompt = protectedProof(authorized, fresh))
                if (BitwardenNativeDocument.bool(fresh, "edit") == false || !restoring && BitwardenNativeDocument.present(fresh, "deletedDate")) readOnly()
                if (!projected.editable && !(projected.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED && protectedProof(authorized, fresh)) && !(restoring && projected.readOnlyReason == BitwardenVaultReadOnlyReason.TRASHED)) readOnly()
                if (restoring && !BitwardenNativeDocument.present(fresh, "deletedDate")) conflict()
                check(key.encKey.size == 32)
            } finally { userKey.clear(); orgs.values.forEach(SymmetricKey::clear) }
        }
        return fresh
    }
    private suspend fun <T> withCipherKey(account: BitwardenVaultAccount, source: JsonObject, block: suspend (SymmetricKey) -> T): T {
        if ((BitwardenNativeDocument.int(source, "reprompt") ?: 0) != 0 && !(BitwardenNativeDocument.int(source, "reprompt") == 1 && protectedProof(account, source)) || BitwardenNativeDocument.bool(source, "viewPassword") == false) readOnly()
        val userKey = decodeKey(account)
        val organizations = try { BitwardenNativeDocument.organizationKeys(cachedRoot(account)["profile"] as JsonObject, userKey) } catch (failure: Throwable) { userKey.clear(); throw failure }
        val key = try { BitwardenNativeDocument.cipherKey(source, userKey, organizations) } catch (failure: Exception) { userKey.clear(); organizations.values.forEach(SymmetricKey::clear); readOnly() }
        try { return block(key) } finally { key.clear(); userKey.clear(); organizations.values.forEach(SymmetricKey::clear) }
    }
    private fun cachedRoot(account: BitwardenVaultAccount): JsonObject = snapshots[fingerprint(account)]?.let { parse(it.encryptedSyncJson, SYNC_LIMIT, "sync") } ?: throw BitwardenVaultException(BitwardenVaultError.LOCKED)
    private fun rawCipher(account: BitwardenVaultAccount, id: String): JsonObject = (cachedRoot(account)["ciphers"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().singleOrNull { BitwardenNativeDocument.text(it, "id") == id } ?: conflict()
    private fun rawFolder(account: BitwardenVaultAccount, id: String): JsonObject = (cachedRoot(account)["folders"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().singleOrNull { BitwardenNativeDocument.text(it, "id") == id } ?: conflict()
    private fun rawAttachment(cipher: JsonObject, id: String): JsonObject = (cipher["attachments"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().singleOrNull { BitwardenNativeDocument.text(it, "id") == id } ?: conflict()
    private fun currentAccount(account: BitwardenVaultAccount): BitwardenVaultAccount {
        validateEnvironment(account)
        val hash = fingerprint(account)
        val current = sessions[hash] ?: account
        return current.copy(securityOperationId = account.securityOperationId ?: securityFrozen[hash] ?: current.securityOperationId,
            serverDeleted = account.serverDeleted || hash in deletedAccounts || current.serverDeleted)
    }
    private fun writableAccount(account: BitwardenVaultAccount): BitwardenVaultAccount {
        val current = currentAccount(account)
        if (current.securityOperationId != null || current.serverDeleted) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, current)
        if (current.requiresReauthentication || fingerprint(current) in reauthRequired) throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, current.copy(requiresReauthentication = true))
        if (current.requiresReconciliation || fingerprint(current) in frozen) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, current.copy(requiresReconciliation = true))
        cachedRoot(current)
        return current
    }
    private fun decodeKey(account: BitwardenVaultAccount): SymmetricKey = try { JvmBitwardenCrypto.decodeKey(account.vaultKeyBase64) } catch (_: Exception) { mismatch() }
    private fun validateEnvironment(account: BitwardenVaultAccount) {
        fun valid(url: String) { val uri = URI(url); require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null && !uri.path.contains("..")) }
        valid(account.vaultUrl); valid(account.apiUrl); valid(account.identityUrl)
        val host = URI(account.vaultUrl).host.lowercase()
        val expected = when (host) {
            "vault.bitwarden.com" -> "https://api.bitwarden.com" to "https://identity.bitwarden.com"
            "vault.bitwarden.eu" -> "https://api.bitwarden.eu" to "https://identity.bitwarden.eu"
            else -> "${account.vaultUrl.trimEnd('/')}/api" to "${account.vaultUrl.trimEnd('/')}/identity"
        }
        if (account.apiUrl.trimEnd('/') != expected.first || account.identityUrl.trimEnd('/') != expected.second) mismatch()
        if (account.email.isBlank() || account.accessToken.isBlank() || account.vaultKeyBase64.isBlank()) mismatch()
    }
    private suspend fun request(account: BitwardenVaultAccount, method: String, path: String, body: JsonObject? = null, write: Boolean = false): Pair<BitwardenVaultAccount, BitwardenHttpResponse> {
        val bytes = body?.toString()?.encodeToByteArray()
        try { return requestBytes(account, method, path, bytes, "application/json", write) } finally { bytes?.fill(0) }
    }
    private suspend fun requestBytes(account: BitwardenVaultAccount, method: String, path: String, body: ByteArray?, contentType: String, write: Boolean,
        allowBodyWrite: (() -> Boolean)? = null): Pair<BitwardenVaultAccount, BitwardenHttpResponse> {
        validateEnvironment(account)
        if (account.accountId.isNotBlank()) {
            val current = currentAccount(account)
            if (current.securityOperationId != null || current.serverDeleted) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, current)
        }
        if (account.accountId.isNotBlank() && (account.requiresReauthentication || fingerprint(account) in reauthRequired))
            throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION, account.copy(requiresReauthentication = true))
        checkCurrent()
        val connection = BitwardenSendConnection(account.vaultUrl, account.identityUrl, account.apiUrl, account.email, account.deviceIdentifier, account.accessToken, account.refreshToken, account.accessTokenExpiresAtEpochMillis, account.vaultKeyBase64)
        val (updated, response) = auth.authorizedRequest(connection, replayable = allowBodyWrite == null) { current ->
            checkCurrent()
            if (allowBodyWrite?.invoke() == false) conflict()
            if (write) writeAttempted = true
            BitwardenHttpRequest(method, "${current.apiUrl}$path", mapOf("Authorization" to "Bearer ${current.accessToken}", "Content-Type" to contentType, "Accept" to "application/json", "Cache-Control" to "no-store", "Bitwarden-Client-Name" to "desktop", "Bitwarden-Client-Version" to "2025.9.1"), body, allowBodyWrite = allowBodyWrite)
        }
        checkCurrent()
        if (write && response.isSuccessful) successfulWriteResponses++
        val authorized = account.copy(accessToken = updated.accessToken, refreshToken = updated.refreshToken, accessTokenExpiresAtEpochMillis = updated.accessTokenExpiresAtEpochMillis)
        if (account.accountId.isNotBlank()) synchronized(publicationLock) { checkCurrent(); sessions[fingerprint(account)] = authorized }
        return authorized to response
    }
    private fun requireSuccess(response: BitwardenHttpResponse) {
        if (response.isSuccessful) return
        response.body.fill(0)
        throw BitwardenVaultException(when (response.statusCode) { 401 -> BitwardenVaultError.AUTHENTICATION; 403 -> BitwardenVaultError.READ_ONLY; 409, 412 -> BitwardenVaultError.CONFLICT; else -> BitwardenVaultError.NETWORK })
    }
    private fun parseResponse(response: BitwardenHttpResponse, limit: Int, section: String = "sync"): JsonObject {
        requireSuccess(response)
        try {
            if (response.body.size > limit) throw BitwardenVaultException(BitwardenVaultError.LIMIT_EXCEEDED)
            val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            return parse(decoder.decode(ByteBuffer.wrap(response.body)).toString(), limit, section)
        } finally { response.body.fill(0) }
    }
    private fun parse(source: String, limit: Int, section: String): JsonObject = try { BitwardenNativeDocument.normalize(BitwardenWireJson.parseObject(source, limit), section) } catch (failure: BitwardenVaultException) { throw failure } catch (_: Exception) { invalid() }
    private suspend fun <T> operation(block: suspend () -> T): T {
        val expected = generation.get()
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                if (generation.get() != expected) throw BitwardenVaultException(BitwardenVaultError.LOCKED)
                activeGeneration = expected
                try {
                    currentCoroutineContext().ensureActive()
                    val value = block()
                    try { currentCoroutineContext().ensureActive(); checkCurrent(); value }
                    catch (failure: Throwable) {
                        if (value is ByteArray) value.fill(0)
                        if (value is BitwardenProtectedResult.Bytes) value.bytes.fill(0)
                        if (value is BitwardenProtectedResult.SteamOnlineSource) value.lease.close()
                        throw failure
                    }
                }
                catch (failure: BitwardenVaultException) { throw failure }
                catch (failure: CancellationException) { throw failure }
                catch (_: IllegalArgumentException) { throw BitwardenVaultException(BitwardenVaultError.INVALID_RESPONSE) }
                catch (_: Exception) { throw BitwardenVaultException(BitwardenVaultError.NETWORK) }
            }
        }
    }
    private fun checkCurrent() { if (generation.get() != activeGeneration) throw BitwardenVaultException(BitwardenVaultError.LOCKED) }
    private fun fingerprint(account: BitwardenVaultAccount): String {
        val bytes = listOf(account.accountId, account.vaultUrl, account.apiUrl, account.identityUrl, canonicalEmail(account.email), account.vaultKeyBase64).joinToString("\u0000").encodeToByteArray()
        return try { MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) } } finally { bytes.fill(0) }
    }
    private fun canonicalEmail(email: String) = email.trim().lowercase(java.util.Locale.ROOT)
    private fun sameIdentity(first: BitwardenVaultAccount, second: BitwardenVaultAccount): Boolean =
        first.accountId == second.accountId && first.vaultUrl == second.vaultUrl && first.identityUrl == second.identityUrl &&
            first.apiUrl == second.apiUrl && canonicalEmail(first.email) == canonicalEmail(second.email)
    private fun sameUserKey(first: BitwardenVaultAccount, second: BitwardenVaultAccount): Boolean {
        val a = decodeKey(first); val b = try { decodeKey(second) } catch (failure: Throwable) { a.clear(); throw failure }
        return try { MessageDigest.isEqual(a.encKey, b.encKey) and MessageDigest.isEqual(a.macKey, b.macKey) }
        finally { a.clear(); b.clear() }
    }
    private fun safeId(id: String): String { require(Regex("[A-Za-z0-9-]{1,128}").matches(id)); return id }
    private fun transferUrl(account: BitwardenVaultAccount, source: String): String {
        val url = URI(account.apiUrl + "/").resolve(source)
        require(url.scheme == "https" && !url.host.isNullOrBlank() && url.userInfo == null && url.fragment == null)
        return url.toString()
    }
    private fun transferHeaders(account: BitwardenVaultAccount, url: String): Map<String, String> {
        val api = URI(account.apiUrl); val target = URI(url)
        return if (api.host == target.host && api.port == target.port && target.path.startsWith(api.path.trimEnd('/') + "/")) mapOf("Authorization" to "Bearer ${account.accessToken}") else emptyMap()
    }
    private fun attachmentKey(metadata: JsonObject, parent: SymmetricKey): SymmetricKey {
        val envelope = BitwardenNativeDocument.text(metadata, "key") ?: return parent.copy() // Legacy attachments use cipher key.
        require(envelope.startsWith("2."))
        return JvmBitwardenCrypto.decryptSymmetricKey(envelope, parent)
    }
    private fun stringAlias(source: JsonObject, name: String): String? = source.entries.singleOrNull { it.key.equals(name, true) }?.value?.let { if (it == JsonNull) null else it.jsonPrimitive.content }
    private fun intAlias(source: JsonObject, name: String): Int? = source.entries.singleOrNull { it.key.equals(name, true) }?.value?.jsonPrimitive?.intOrNull
    private fun objectAlias(source: JsonObject, name: String): JsonObject? = source.entries.singleOrNull { it.key.equals(name, true) }?.value as? JsonObject
    private fun multipart(key: String, filename: String, bytes: ByteArray): Pair<String, ByteArray> {
        val boundary = "Monica${UUID.randomUUID().toString().replace("-", "")}"
        val output = ByteArrayOutputStream()
        fun write(text: String) { val data = text.encodeToByteArray(); try { output.write(data) } finally { data.fill(0) } }
        write("--$boundary\r\nContent-Disposition: form-data; name=\"key\"\r\n\r\n$key\r\n")
        write("--$boundary\r\nContent-Disposition: form-data; name=\"data\"; filename=\"$filename\"\r\nContent-Type: application/octet-stream\r\n\r\n")
        output.write(bytes); write("\r\n--$boundary--\r\n")
        return boundary to output.toByteArray()
    }
    private fun decryptFile(bytes: ByteArray, key: SymmetricKey): ByteArray {
        require(bytes.size in 65..ATTACHMENT_LIMIT && bytes[0] == 2.toByte() && (bytes.size - 49) % 16 == 0)
        val iv = bytes.copyOfRange(1, 17); val expected = bytes.copyOfRange(17, 49)
        val actual = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key.macKey, "HmacSHA256")); update(iv); update(bytes, 49, bytes.size - 49); doFinal() }
        try {
            require(MessageDigest.isEqual(expected, actual)) { "Attachment authentication failed" }
            return Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key.encKey, "AES"), IvParameterSpec(iv)); doFinal(bytes, 49, bytes.size - 49) }
        } finally { iv.fill(0); expected.fill(0); actual.fill(0) }
    }
    private fun invalid(): Nothing = throw BitwardenVaultException(BitwardenVaultError.INVALID_RESPONSE)
    private fun mismatch(): Nothing = throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
    private fun requireReauthentication(account: BitwardenVaultAccount, error: BitwardenVaultError): Nothing {
        val retained = account.copy(requiresReauthentication = true)
        synchronized(publicationLock) { checkCurrent(); reauthRequired += fingerprint(account); sessions[fingerprint(account)] = retained }
        throw BitwardenVaultException(error, retained)
    }
    private fun conflict(): Nothing = throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
    private fun readOnly(): Nothing = throw BitwardenVaultException(BitwardenVaultError.READ_ONLY)
    companion object {
        private const val SYNC_LIMIT = 64 * 1024 * 1024
        private const val DOCUMENT_LIMIT = 8 * 1024 * 1024
        private const val ATTACHMENT_LIMIT = 32 * 1024 * 1024
    }
}
