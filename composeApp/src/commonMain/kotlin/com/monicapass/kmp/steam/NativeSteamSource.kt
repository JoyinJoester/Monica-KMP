package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFilePayload
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class SteamOnlineAccount(val id: String, val title: String, val accountName: String) {
    override fun toString() = "SteamOnlineAccount(<redacted>)"
}

/** Process-only projection, never an editable local VaultSecureItem or a persisted mirror. */
class NativeSteamAccount internal constructor(internal val owner: NativeSteamSource, val entryId: String,
    val payload: SteamMaFilePayload, internal val original: Any, val writable: Boolean) {
    val id = "native-steam:${owner.key.length}:${owner.key}:${entryId.length}:$entryId"
    val online = SteamOnlineAccount(id, payload.displayName, payload.accountName)
    val session get() = SteamSession(steamId = payload.steamId, deviceId = payload.deviceId, identitySecret = payload.identitySecret,
        accessToken = payload.accessToken, steamLoginSecure = payload.steamLoginSecure, sessionId = payload.sessionId,
        sharedSecret = payload.sharedSecretBase64, revocationCode = payload.revocationCode)
    override fun toString() = "NativeSteamAccount(<redacted>)"
}

interface NativeSteamSource {
    val key: String
    val name: String
    val current: Boolean
    /** Remote attachment replacement always needs a separate review after Steam authentication. */
    val requiresSessionReview: Boolean get() = false
    val requiresSessionPassword: Boolean get() = false
    val expiresAtEpochMillis: Long? get() = null
    fun close() {}
    suspend fun accounts(): List<NativeSteamAccount>
    /** One source check per displayed code window; no per-account payload projection. */
    suspend fun validateCurrent(): Unit = throw IllegalArgumentException("Source validation unavailable")
    suspend fun validate(account: NativeSteamAccount)
    suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession)
    suspend fun completeIdentity(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession): Unit =
        throw IllegalArgumentException("Identity completion unavailable")
    suspend fun saveSessionAuthorized(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession, password: String?, completeIdentity: Boolean) {
        require(!requiresSessionPassword)
        if (completeIdentity) completeIdentity(account, authenticated) else saveSession(account, authenticated)
    }
}

/** Memory-only review bound to the exact source projection and authenticated result. */
class NativeSteamIdentityReview internal constructor(internal val account: NativeSteamAccount,
    internal val authenticated: SteamAuthenticatedSession) {
    val sourceName get() = account.owner.name
    val title get() = account.online.title
    val accountName get() = authenticated.accountName
    val steamId get() = authenticated.steamId
    val codeOnly get() = account.payload.identitySecret.isBlank()
    override fun toString() = "NativeSteamIdentityReview(<redacted>)"
}

/** Single-use, memory-only approval for a remote maFile replacement after authentication. */
class NativeSteamSessionReview internal constructor(internal val account: NativeSteamAccount,
    internal val authenticated: SteamAuthenticatedSession, internal val requestToken: Long,
    internal val generation: Long, val completingIdentity: Boolean) {
    val sourceName get() = account.owner.name
    val title get() = account.online.title
    val accountName get() = authenticated.accountName
    val steamId get() = authenticated.steamId
    val requiresPassword get() = account.owner.requiresSessionPassword
    override fun toString() = "NativeSteamSessionReview(<redacted>)"
}

class KeePassNativeSteamSource(override val key: String, override val name: String,
    private val native: NativeKeePassSession, private val workspace: NativeKeePassWorkspace,
    private val eligible: () -> Boolean, private val onWritten: (NativeKeePassWorkspace) -> Unit) : NativeSteamSource {
    override val current get() = eligible()
    private fun guard() { if (!current) throw KeePassProviderException(KeePassFailureCode.LOCKED) }
    private fun projectionEligible() = workspace.readOnlyReasons.all { it == KeePassReadOnlyReason.SOURCE_READ_ONLY }
    override suspend fun validateCurrent() {
        guard(); require(projectionEligible())
        native.validateRevision(workspace.revision); guard()
    }
    private suspend fun read(id: String): Pair<NativeKeePassEntryDetail, SteamMaFilePayload>? {
        guard(); currentCoroutineContext().ensureActive()
        val detail = native.checkedEntry(id, workspace.revision); guard()
        if (!KeePassSteamPayload.isReadable(detail)) return null
        val read = native.checkedEntryWithAttachment(id, workspace.revision, KeePassSteamPayload.attachmentName(detail), KeePassSteamPayload.MAX_BYTES)
        return try {
            guard(); val payload = KeePassSteamPayload.decode(read)
            requireUnambiguousSteamJson(payload.rawJson)
            read.detail to payload
        } finally { read.bytes.fill(0) }
    }
    override suspend fun accounts(): List<NativeSteamAccount> {
        guard(); require(projectionEligible())
        require(workspace.entries.size <= 5000)
        val values = mutableListOf<NativeSteamAccount>(); var payloadBytes = 0
        for (entry in workspace.entries.filterNot { it.recycled }) {
            val (detail, payload) = read(entry.id) ?: continue
            payloadBytes += payload.rawJson.encodeToByteArray().size; require(payloadBytes <= 8 * 1024 * 1024)
            values += NativeSteamAccount(this, entry.id, payload, detail, workspace.writable && entry.writable)
            require(values.size <= 1000)
        }
        guard(); return values
    }
    override suspend fun validate(account: NativeSteamAccount) {
        guard(); require(account.owner === this && projectionEligible())
        val checked = read(account.entryId) ?: throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        if (checked.first != account.original || checked.second != account.payload) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        guard()
    }
    override suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, false)
    override suspend fun completeIdentity(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, true)
    private suspend fun update(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession, completeIdentity: Boolean) {
        require(account.writable); validate(account)
        val original = account.original as NativeKeePassEntryDetail
        val name = KeePassSteamPayload.attachmentName(original)
        val hash = original.attachments.single { it.name == name }.hash
        val bytes = if (completeIdentity) SteamMaFileSessionUpdate.completeIdentity(account.payload, authenticated, KeePassSteamPayload.MAX_BYTES)
            else SteamMaFileSessionUpdate.encode(account.payload, authenticated, KeePassSteamPayload.MAX_BYTES)
        try {
            guard(); currentCoroutineContext().ensureActive()
            val result = native.replaceAttachment(account.entryId, name, hash, bytes, workspace.revision)
            guard(); onWritten(result)
        } finally { bytes.fill(0) }
    }
}

class MdbxNativeSteamSource(override val key: String, override val name: String,
    private val native: MdbxWorkspaceSession, private val revision: MdbxRevision,
    private val eligible: () -> Boolean,
    private val onAcknowledged: (MdbxWriteResult) -> Unit = {},
    private val onMaintenanceFailure: (MdbxWriteResult) -> Unit = {},
    private val onWritten: (MdbxWriteResult) -> Unit) : NativeSteamSource {
    override val current get() = eligible()
    private fun guard() { if (!current) throw MdbxWorkspaceException(MdbxProblem.LOCKED) }
    override suspend fun validateCurrent() {
        guard()
        // collections checks the native head/source revision, and reads only one bounded page.
        native.folders(expected = revision); guard()
    }
    private suspend fun read(id: String): NativeSteamAccount {
        guard(); currentCoroutineContext().ensureActive()
        val detail = native.exportItem(id, revision); guard()
        requireUnambiguousSteamJson(detail.payload)
        requireUnambiguousSteamJson(MdbxSteamPayload.decode(detail).rawJson)
        return NativeSteamAccount(this, id, MdbxSteamPayload.decode(detail), detail, true)
    }
    override suspend fun accounts(): List<NativeSteamAccount> {
        val allFolders = mutableListOf<MdbxFolder>(); var cursor: String? = null
        val seenFolders = mutableSetOf<String>(); val folderCursors = mutableSetOf<String>()
        do {
            guard(); val page = native.folders(cursor, revision); guard()
            require(page.items.none { !seenFolders.add(it.id) })
            allFolders += page.items; require(allFolders.size <= 5000)
            cursor = page.cursor; require(cursor == null || folderCursors.add(cursor))
        } while (cursor != null)
        val values = mutableListOf<NativeSteamAccount>(); val ids = mutableSetOf<String>(); var payloadBytes = 0
        for (folder in allFolders.filterNot { it.deleted }) {
            cursor = null; val seenCursors = mutableSetOf<String>()
            do {
                guard(); val page = native.items(folder.id, revision, cursor); guard()
                require(page.items.none { !ids.add(it.id) }); require(ids.size <= 10000)
                for (item in page.items.filter { it.type == "steam-mafile" && !it.deleted }) {
                    val account = read(item.id)
                    payloadBytes += account.payload.rawJson.encodeToByteArray().size; require(payloadBytes <= 8 * 1024 * 1024)
                    values += account; require(values.size <= 1000)
                }
                cursor = page.cursor; require(cursor == null || seenCursors.add(cursor))
            } while (cursor != null)
        }
        guard(); return values
    }
    override suspend fun validate(account: NativeSteamAccount) {
        guard(); require(account.owner === this)
        val checked = read(account.entryId)
        val original = account.original as MdbxDetail; val next = checked.original as MdbxDetail
        if (next.item != original.item || next.payload != original.payload || next.attachments != original.attachments ||
            checked.payload != account.payload) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        guard()
    }
    override suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, false)
    override suspend fun completeIdentity(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) = update(account, authenticated, true)
    private suspend fun update(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession, completeIdentity: Boolean) {
        validate(account)
        val change = if (completeIdentity) MdbxSteamPayload.completeIdentity(account.original as MdbxDetail, authenticated)
            else MdbxSteamPayload.sessionChange(account.original as MdbxDetail, authenticated)
        guard(); currentCoroutineContext().ensureActive()
        val result = native.write(revision, change); guard(); onWritten(result)
        try {
            result.operation?.let { native.acknowledgeOperation(it) }
            onAcknowledged(result)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { onMaintenanceFailure(result) }
    }
}
