package com.monicapass.kmp.steam

import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.presentation.nativeSteamRaw
import kotlinx.coroutines.*
import kotlin.test.*

internal class BitwardenSteamTestBackend : BitwardenVaultService by UnavailableBitwardenVaultService {
    override val available = true
    var account = BitwardenVaultAccount("synthetic", "https://vault.example.test", "https://vault.example.test/identity",
        "https://vault.example.test/api", "synthetic@example.test", "device", "access", vaultKeyBase64 = "synthetic-key")
    var document = "synthetic-encrypted-native-document"
    var ciphers = listOf(BitwardenVaultCipher("steam", 2, "Steam sample", "", null, false, 0, emptyMap(),
        listOf(BitwardenVaultCustomField("Monica.Type", "steam_mafile_v1")), emptyList(),
        listOf(BitwardenVaultAttachment("file", "synthetic.maFile", nativeSteamRaw.length.toLong() + 65)), "revision"))
    var payloads = mutableMapOf("file" to nativeSteamRaw)
    var downloaded = mutableListOf<ByteArray>()
    var syncs = 0
    var downloadGate: CompletableDeferred<Unit>? = null
    var downloadStarted: CompletableDeferred<Unit>? = null
    var syncGate: CompletableDeferred<Unit>? = null
    var syncStarted: CompletableDeferred<Unit>? = null
    fun view() = BitwardenVaultView(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, document, syncs.toLong()), ciphers, emptyList())
    override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view())
    override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = view().copy(snapshot = snapshot)
    override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView {
        syncs++; syncStarted?.complete(Unit)
        syncGate?.let { withContext(NonCancellable) { it.await() } }
        return view()
    }
    override suspend fun downloadAttachmentBounded(account: BitwardenVaultAccount, cipherId: String, attachmentId: String, maxPlaintextBytes: Int): ByteArray {
        assertEquals(BitwardenSteamPayload.MAX_BYTES, maxPlaintextBytes)
        val bytes = payloads.getValue(attachmentId).encodeToByteArray()
        downloaded += bytes; downloadStarted?.complete(Unit)
        downloadGate?.let { withContext(NonCancellable) { it.await() } }
        return bytes
    }
}

class BitwardenNativeSteamSourceTest {
    private fun source(backend: BitwardenSteamTestBackend, gate: () -> Boolean = { true }, publish: suspend (BitwardenVaultView) -> Unit = {}) =
        BitwardenNativeSteamSource("bitwarden:test", "Synthetic", backend, backend.view(), { gate() }, publish)

    @Test fun writerReceivesExactOriginalAttachmentAndSourceIsRetiredAfterOneAttempt() = runBlocking {
        val backend = BitwardenSteamTestBackend(); var writes = 0
        val source = BitwardenNativeSteamSource("bitwarden:test", "Synthetic", backend, backend.view(), { true }, {},
            writer = { view, cipher, attachmentId, raw, authenticated ->
                assertEquals(backend.view().snapshot.encryptedSyncJson, view.snapshot.encryptedSyncJson)
                assertEquals(backend.ciphers.single(), cipher); assertEquals("file", attachmentId)
                assertEquals(nativeSteamRaw, raw); assertEquals("updated", authenticated.accessToken); writes++
            })
        val account = source.accounts().single()
        assertTrue(account.writable); assertTrue(source.requiresSessionReview)
        source.saveSession(account, SteamAuthenticatedSession(account.payload.steamId, "synthetic", "updated", "refresh"))
        assertEquals(1, writes); assertFalse(source.current)
        assertFailsWith<BitwardenVaultException> { source.saveSession(account, SteamAuthenticatedSession(account.payload.steamId, "synthetic", "updated", "refresh")) }
        assertEquals(1, writes)
    }

    @Test fun readonlyOrAmbiguousLegacySourcesNeverAcquireWriterAndChangedBytesBlockWrite() = runBlocking {
        for (mode in 0..2) {
            val backend = BitwardenSteamTestBackend(); var writes = 0
            val original = backend.ciphers.single()
            when (mode) {
                0 -> backend.ciphers = listOf(original.copy(readOnlyReason = BitwardenVaultReadOnlyReason.SERVER_READ_ONLY))
                1 -> {
                    backend.ciphers = listOf(original.copy(attachments = listOf(original.attachments.single().copy(fileName = "legacy"), BitwardenVaultAttachment("notes", "notes.txt", 10))))
                    backend.payloads["notes"] = "unrelated"
                }
            }
            val source = BitwardenNativeSteamSource("bitwarden:test", "Synthetic", backend, backend.view(), { true }, {},
                writer = { _, _, _, _, _ -> writes++ })
            val account = source.accounts().single()
            if (mode < 2) assertFalse(account.writable) else backend.payloads["file"] = nativeSteamRaw.replace("original-token", "changed")
            assertFails { source.saveSession(account, SteamAuthenticatedSession(account.payload.steamId, "synthetic", "updated", "refresh")) }
            assertEquals(0, writes)
        }
    }

    @Test fun readsOriginalMaFileReadOnlyWithoutLocalMirrorAndWipesDownloadedBytes(): Unit = runBlocking {
        val backend = BitwardenSteamTestBackend(); val source = source(backend)
        val account = source.accounts().single()
        assertEquals(nativeSteamRaw, account.payload.rawJson); assertEquals("original-token", account.session.accessToken)
        assertFalse(account.writable); assertEquals(2, backend.syncs)
        assertTrue(backend.downloaded.all { it.all { byte -> byte == 0.toByte() } })
        source.validate(account); assertEquals(4, backend.syncs)
        assertFailsWith<BitwardenVaultException> { source.saveSession(account, SteamAuthenticatedSession("76561198000000001", "synthetic", "new", "refresh")) }
    }
    @Test fun onlyUnambiguousReadyUnprotectedSupportedLiveMarkersAreRead() = runBlocking {
        val backend = BitwardenSteamTestBackend(); val original = backend.ciphers.single()
        val invalid = listOf(original.copy(customFields = emptyList()),
            original.copy(customFields = listOf(BitwardenVaultCustomField("Monica.Type", "steam_mafile_pending_v1"))),
            original.copy(customFields = original.customFields + original.customFields),
            original.copy(customFields = original.customFields + BitwardenVaultCustomField("monica.type", "other")),
            original.copy(customFields = listOf(original.customFields.single().copy(type = 1))),
            original.copy(reprompt = 1), original.copy(type = 3), original.copy(deletedDate = "deleted"),
            original.copy(readOnlyReason = BitwardenVaultReadOnlyReason.UNREADABLE))
        backend.ciphers = invalid.mapIndexed { index, cipher -> cipher.copy(id = "excluded-$index") } + original
        assertEquals(listOf("steam"), source(backend).accounts().map { it.entryId })
        assertEquals(1, backend.downloaded.size)
    }
    @Test fun namedAttachmentWinsAndLegacyFallbackRequiresOneValidPayload(): Unit = runBlocking {
        val backend = BitwardenSteamTestBackend(); val original = backend.ciphers.single()
        val unrelated = BitwardenVaultAttachment("notes", "notes.txt", 10)
        backend.ciphers = listOf(original.copy(attachments = original.attachments + unrelated))
        source(backend).accounts(); assertEquals(1, backend.downloaded.size)
        backend.ciphers = listOf(original.copy(attachments = listOf(original.attachments.single().copy(fileName = "legacy-ciphertext"), unrelated)))
        backend.payloads["notes"] = "not a maFile"
        source(backend).accounts(); assertEquals(3, backend.downloaded.size)
        backend.payloads["notes"] = nativeSteamRaw
        assertFailsWith<IllegalArgumentException> { source(backend).accounts() }
        backend.ciphers = listOf(original.copy(attachments = original.attachments + original.attachments.single().copy(id = "second")))
        assertFailsWith<IllegalArgumentException> { source(backend).accounts() }
    }
    @Test fun exactEncryptedDocumentChangeInvalidatesEvenWhenProjectionIsUnchanged() = runBlocking {
        val backend = BitwardenSteamTestBackend(); val source = source(backend); val account = source.accounts().single()
        backend.document += "unknown-native-property-change"
        val failure = assertFailsWith<BitwardenVaultException> { source.validate(account) }
        assertEquals(BitwardenVaultError.CONFLICT, failure.error)
    }
    @Test fun attachmentBytesChangeWithSameMetadataRejectsReveal() = runBlocking {
        val backend = BitwardenSteamTestBackend(); val source = source(backend); val account = source.accounts().single()
        backend.payloads["file"] = nativeSteamRaw.replace("original-token", "changed-token")
        assertEquals(BitwardenVaultError.CONFLICT, assertFailsWith<BitwardenVaultException> { source.validate(account) }.error)
    }
    @Test fun completeEnvironmentKeyAndAccountSafetyFlagsAreBound() = runBlocking {
        for (change in listOf<(BitwardenVaultAccount) -> BitwardenVaultAccount>(
            { it.copy(identityUrl = "https://other.example.test") }, { it.copy(apiUrl = "https://other.example.test/api") },
            { it.copy(vaultUrl = "https://other.example.test") }, { it.copy(accountId = "other") },
            { it.copy(email = "other@example.test") }, { it.copy(vaultKeyBase64 = "other") },
            { it.copy(deviceIdentifier = "other-device") },
            { it.copy(requiresReauthentication = true) }, { it.copy(requiresReconciliation = true) },
            { it.copy(securityOperationId = "unknown") }, { it.copy(serverDeleted = true) })) {
            val backend = BitwardenSteamTestBackend(); val source = source(backend); source.accounts()
            backend.account = change(backend.account)
            assertEquals(BitwardenVaultError.IDENTITY_MISMATCH, assertFailsWith<BitwardenVaultException> { source.validateCurrent() }.error)
        }
    }
    @Test fun cancelledOrRevokedLateDownloadCannotPublishAndIsWiped() = runBlocking {
        for (cancelled in listOf(false, true)) {
            val backend = BitwardenSteamTestBackend(); var eligible = true
            backend.downloadStarted = CompletableDeferred(); backend.downloadGate = CompletableDeferred()
            val source = source(backend, { eligible })
            val pending = async { runCatching { source.accounts() } }
            backend.downloadStarted!!.await()
            if (cancelled) pending.cancel() else eligible = false
            backend.downloadGate!!.complete(Unit)
            assertTrue(runCatching { pending.await().isFailure }.getOrDefault(true))
            assertTrue(backend.downloaded.single().all { it == 0.toByte() })
        }
    }
    @Test fun oversizedAndConflictingMaFilesNeverYieldAccounts(): Unit = runBlocking {
        val backend = BitwardenSteamTestBackend(); val original = backend.ciphers.single()
        backend.ciphers = listOf(original.copy(attachments = listOf(original.attachments.single().copy(sizeBytes = 9L * 1024 * 1024))))
        assertFailsWith<IllegalArgumentException> { source(backend).accounts() }; assertTrue(backend.downloaded.isEmpty())
        backend.ciphers = listOf(original)
        backend.payloads["file"] = nativeSteamRaw.replace("\"steamid\":", "\"steamid\":\"76561198000000002\",\"steamid\":")
        assertEquals(BitwardenVaultError.INVALID_RESPONSE, assertFailsWith<BitwardenVaultException> { source(backend).accounts() }.error)
    }
    @Test fun namedMaFileWithoutSharedSecretReportsProviderFailureAndWipesBytes() = runBlocking {
        val backend = BitwardenSteamTestBackend()
        backend.payloads["file"] = nativeSteamRaw.replace("shared_secret", "unsupported_secret")
        assertEquals(BitwardenVaultError.INVALID_RESPONSE, assertFailsWith<BitwardenVaultException> { source(backend).accounts() }.error)
        assertTrue(backend.downloaded.single().all { it == 0.toByte() })
    }
}
