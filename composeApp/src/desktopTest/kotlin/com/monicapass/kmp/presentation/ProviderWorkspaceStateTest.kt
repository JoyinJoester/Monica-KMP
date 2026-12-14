package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.*

class ProviderWorkspaceStateTest {
    @Test fun nativeLocalCreateEditColdReopenAndLockRetainOnlyEncryptedConnection() = runBlocking {
        val directory = Files.createTempDirectory("monica-provider-state-")
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO)
        val location = directory.resolve("synthetic.kdbx").toString()
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("synthetic.kdbx", location, source(location))
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        try {
            vault.create("synthetic-local-master")
            val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, gateway)
            state.hydrate(); state.show()
            state.chooseKeePass(true, "Native", "synthetic-kdbx-master"); state.settle()
            assertNull(state.problem); assertEquals(ProviderPage.KEEPASS, state.page)
            val group = state.keepassWorkspace!!.rootGroupId
            state.saveKeePass(null, group, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Native item", false), NativeKeePassField("Password", "synthetic-entry-secret", true))))
            state.settle(); assertNull(state.problem)
            val id = state.keepassWorkspace!!.entries.single().id
            state.selectKeePassEntry(id); state.settle()
            assertEquals("synthetic-entry-secret", state.keepassDetail!!.fields.single { it.name == "Password" }.value)
            val saved = state.connections.localKeePass.single()
            state.lock(); assertFalse(state.visible); assertNull(state.keepassDetail); assertTrue(state.connections.localKeePass.isEmpty())
            state.hydrate(); assertEquals(saved, state.connections.localKeePass.single())
            state.openSavedKeePass(saved, "synthetic-kdbx-master"); state.settle()
            assertEquals("Native item", state.keepassWorkspace!!.entries.single().title)
            val encoded = storage.read()!!.decodeToString()
            assertFalse(encoded.contains(location)); assertFalse(encoded.contains("synthetic-kdbx-master")); assertFalse(encoded.contains("synthetic-entry-secret"))
            state.lock()
        } finally { vault.close(); directory.toFile().deleteRecursively() }
    }

    @Test fun failedSwitchKeepsOriginalSessionAndSuccessfulRetryResumesOnlyOnce() = runBlocking {
        val dir = Files.createTempDirectory("vault-switch-")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, gateway)
        try {
            vault.create("synthetic-main"); state.hydrate()
            for (name in listOf("one", "two")) {
                val file = dir.resolve("$name.kdbx").toString()
                val native = JvmNativeKeePassSession(gateway.source(file))
                try { native.create(name, KdbxCredentials("fixture-$name")) } finally { native.lock() }
                state.openSelectedKeePass(LocalKeePassSelection("vault.kdbx", file, gateway.source(file)), "fixture-$name", null)
                state.settle(); assertNull(state.problem)
            }
            assertTrue(state.sourceTiles().all { it.open })
            state.lockLocal(state.sourceTiles().first().key)
            val (one, two) = state.sourceTiles()
            assertNotEquals(one.name, two.name)
            val original = state.keepassWorkspace!!
            var opened = 0
            state.openSourceTile(one, true) { opened++ }; state.consumePasswordSource()
            assertEquals(0, opened)
            state.openSourceTile(one, true) { opened++ }
            state.openSavedKeePass(state.connections.localKeePass.first(), "wrong"); state.settle()
            assertEquals(ProviderProblem.AUTHENTICATION, state.problem)
            assertSame(original, state.keepassWorkspace); assertEquals(two.key, state.activeKey)
            state.openSavedKeePass(state.connections.localKeePass.first(), "fixture-one"); state.settle()
            state.consumePasswordSource(); state.consumePasswordSource(); assertEquals(1, opened)
            state.setDefaultLoginSource(two.key); state.settle()
            state.reorderSourceTiles(listOf(one.key, two.key), two.key, one.key); state.settle()
            state.lock(); vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-main")); state.hydrate()
            assertEquals(two.key, state.connections.defaultLoginSource); assertEquals(two.key, state.sourceTiles().first().key)
            state.forget(two.key); state.settle(); assertNull(state.connections.defaultLoginSource)
            assertEquals(listOf(one.key), state.connections.sourceTileOrder)
        } finally { state.lock(); vault.close(); dir.toFile().deleteRecursively() }
    }

    @Test fun localFilesShareOnlyScreenSummariesAndAlwaysWriteToTheSelectedFile() = runBlocking {
        val dir = Files.createTempDirectory("multi-local-")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, gateway)
        try {
            vault.create("synthetic-main"); state.hydrate()
            for (name in listOf("one", "two")) {
                val file = dir.resolve("$name.kdbx").toString()
                val native = JvmNativeKeePassSession(gateway.source(file))
                try {
                    val ws = native.create(name, KdbxCredentials("fixture-$name"))
                    native.createEntry(ws.rootGroupId, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", name, false),
                        NativeKeePassField("UserName", "fixture", false), NativeKeePassField("Password", "synthetic", true))))
                } finally { native.lock() }
                state.openSelectedKeePass(LocalKeePassSelection("same.kdbx", file, gateway.source(file)), "fixture-$name", null)
                state.settle(); assertNull(state.problem)
            }
            val (one, two) = state.sourceTiles()
            val old = state.loginSources().single()
            assertEquals(two.key, old.id)
            assertEquals(listOf(two.key), state.clientCredentialSources().map { it.id })
            val sources = state.uiLoginSources()
            assertEquals(2, sources.map { it.name }.distinct().size)
            assertEquals(setOf("one", "two"), sources.map { it.passwordSummaries(false).single().title }.toSet())
            val first = sources.single { it.id == one.key }
            val id = first.summaries().single().id
            assertNull(first.resolve(id))
            state.openNativeLogin(first, id, fromPasswordList = true, inMonica = true); state.settle()
            assertEquals(one.key, state.activeKey); assertEquals(id, state.keepassDetail?.entry?.id)
            assertFalse(old.current()); assertFalse(first.current())
            state.saveKeePass(id, state.keepassWorkspace!!.rootGroupId,
                NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "edited", false)), expectedRevision = state.keepassWorkspace!!.revision))
            state.settle(); assertNull(state.problem)
            state.home(); assertTrue(state.sourceTiles().all { it.open }); assertTrue(state.loginSources().isEmpty())
            state.searchConnectedVaults(); withTimeout(10_000) { while (state.searchBusy) delay(5) }
            assertEquals(setOf("edited", "two"), state.searchResults.map { it.title }.toSet())
            state.openSearchResult(state.searchResults.single { it.title == "two" }, { fail() }, {}); state.settle()
            assertEquals(two.key, state.activeKey); assertFalse(old.current())
            val catalog = state.itemCatalogs().single { it.key == one.key }
            catalog.open(catalog.rows(NativeItemPage.VAULT_V2).single(), inMonica = true)
            assertEquals("edited", state.keepassDetail?.entry?.title)
            val active = state.keepassWorkspace
            val replacement = JvmNativeKeePassSession(gateway.source(dir.resolve("two.kdbx").toString()))
            try {
                val ws = replacement.open(KdbxCredentials("fixture-two"))
                assertEquals("two", ws.entries.single().title)
                replacement.createGroup(ws.rootGroupId, "outside")
            } finally { replacement.lock() }
            state.openSourceTile(two, true) { fail("Stale file opened") }; state.settle()
            assertEquals(ProviderProblem.CONFLICT, state.problem); assertSame(active, state.keepassWorkspace)
            assertTrue(state.keepassWorkspace!!.writable); assertFalse(state.sourceTiles().single { it.key == two.key }.open)
            state.openSavedKeePass(state.connections.localKeePass.last(), "fixture-two"); state.settle()
            val leases = state.uiLoginSources(); assertEquals(2, leases.size)
            state.suspendForBackground(); state.resumeAfterBackground()
            assertTrue(leases.none { it.current() }); assertTrue(state.sourceTiles().none { it.open })
            state.openSavedKeePass(state.connections.localKeePass.first(), "fixture-one"); state.settle()
            assertEquals("edited", state.keepassWorkspace!!.entries.single().title)
            state.home(); state.forget(one.key); state.settle(); assertTrue(state.uiLoginSources().isEmpty())
            assertTrue(Files.exists(dir.resolve("one.kdbx")))
        } finally { state.lock(); vault.close(); dir.toFile().deleteRecursively() }
    }

    @Test fun remoteShortcutsAreScopedToAccountAndRemovingThemKeepsTheFile() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val dav = MemoryDav()
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            vault.create("synthetic-main"); state.hydrate()
            state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "fixture", "fixture")); state.settle()
            val saved = state.connections.webDav.single()
            val path = WebDavPath("work/one.kdbx")
            state.openRemoteKeePass(path, "fixture", create = true); state.settle(); assertNull(state.problem)
            val key = state.activeKey
            assertEquals(listOf(path.value), vault.getProviderConnections().remoteKeePassFiles[key])
            val first = state.sourceTiles().single()
            state.setDefaultLoginSource(first.key); state.settle()
            assertEquals(first.key, vault.getProviderConnections().defaultLoginSource)
            val other = WebDavPath("personal/one.kdbx")
            state.openRemoteKeePass(other, "fixture", create = true); state.settle()
            val current = state.sourceTiles().single { it.open }
            assertNotEquals(first.key, current.key); assertNotEquals(first.name, current.name)
            val previous = state.keepassWorkspace
            var resumed = 0
            state.openSourceTile(state.sourceTiles().single { it.key == first.key }, inMonica = true) { resumed++ }
            state.openRemoteKeePass(path, "incorrect", savedId = saved.id); state.settle()
            assertSame(previous, state.keepassWorkspace); assertEquals(current.key, state.activeSourceKey)
            assertEquals(0, resumed); assertNotNull(state.problem)
            state.openRemoteKeePass(path, "fixture", savedId = saved.id); state.settle(); assertNull(state.problem)
            state.consumePasswordSource(); state.consumePasswordSource()
            assertEquals(1, resumed); assertEquals(path.parent, state.directory)
            assertEquals(first.key, state.activeSourceKey); assertEquals(first.key, state.loginSources().single().id)
            assertEquals(first.key, state.itemCatalogs().single().key)
            state.home(); state.forgetRemoteFile(key, path.value); state.settle()
            assertNull(vault.getProviderConnections().defaultLoginSource)
            state.forgetRemoteFile(key, other.value); state.settle()
            assertTrue(vault.getProviderConnections().remoteKeePassFiles.isEmpty()); assertTrue(path in dav.objects)
        } finally { state.lock(); vault.close() }
    }

    @Test fun remoteDefaultSurvivesEvictionAndFollowsOnlyVerifiedMoves() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val dav = object : MemoryDav() {
            override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult {
                if (destination in objects) return WebDavWriteResult.Conflict
                objects[destination] = objects.remove(source)!!
                return WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK)
            }
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            vault.create("synthetic-main"); state.hydrate()
            state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "fixture", "fixture")); state.settle()
            val saved = state.connections.webDav.single()
            val key = state.activeKey
            val path = WebDavPath("one.kdbx")
            state.openRemoteKeePass(path, "fixture", create = true); state.settle()
            val original = state.sourceTiles().single().key
            state.home()
            val before = vault.getProviderConnections()
            val recent = (1..11).map { "old-$it.kdbx" } + path.value
            vault.saveProviderConnections(before.copy(remoteKeePassFiles = mapOf(key to recent), defaultLoginSource = original,
                sourceTileOrder = listOf(original)), vault.sessionGeneration, before)
            state.hydrate(); state.openWebDav(saved); state.settle()
            val fresh = WebDavPath("fresh.kdbx")
            state.openRemoteKeePass(fresh, "fixture", create = true); state.settle()
            val paths = state.connections.remoteKeePassFiles.getValue(key)
            assertEquals(12, paths.size); assertTrue(path.value in paths); assertEquals(fresh.value, paths.first())
            state.home(); state.openWebDav(saved); state.settle()
            val entry = dav.list(WebDavPath.Root).single { it.path == path }
            state.moveRemote(entry, fresh); state.settle()
            assertEquals(ProviderProblem.CONFLICT, state.problem); assertEquals(original, state.connections.defaultLoginSource)
            val target = WebDavPath("renamed.kdbx")
            state.moveRemote(entry, target); state.settle()
            assertTrue(state.writeFrozen); assertEquals(original, state.connections.defaultLoginSource)
            state.acknowledgeReviewedWrites(); state.settle()
            val moved = remoteSourceKey(saved.id, target.value)
            assertFalse(state.writeFrozen); assertEquals(moved, state.connections.defaultLoginSource)
            assertEquals(listOf(moved), state.connections.sourceTileOrder)
            state.home(); state.forget(key); state.settle()
            assertNull(state.connections.defaultLoginSource); assertTrue(state.connections.sourceTileOrder.isEmpty())
            assertTrue(state.connections.remoteKeePassFiles.isEmpty()); assertTrue(target in dav.objects)
        } finally { state.lock(); vault.close() }
    }

    @Test fun uncertainBackupPersistsAcrossColdVaultOpenAndStopsAnotherUploadUntilReview() = runBlocking {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO)
        val dav = MemoryDav().apply { uncertain = true }
        vault.create("synthetic-master")
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            state.hydrate(); state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "synthetic-user", "synthetic-password")); state.settle()
            state.backup("synthetic.mkv-backup"); state.settle()
            assertTrue(state.writeFrozen); assertEquals(ProviderProblem.UNCERTAIN, state.problem)
            state.backup("duplicate.mkv-backup"); state.settle(); assertEquals(1, dav.creates)
            val saved = state.connections.webDav.single()
            state.lock(); vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master"))
            state.hydrate(); state.openWebDav(saved); state.settle(); assertTrue(state.writeFrozen)
            assertFalse(storage.read()!!.decodeToString().contains("synthetic-password"))
            state.acknowledgeReviewedWrites(); state.settle(); assertFalse(state.writeFrozen)
            state.lock()
        } finally { vault.close() }
    }

    @Test fun lateDirectoryReadCannotSaveCredentialsOrRepopulateAfterLock() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val dav = object : MemoryDav() { override suspend fun list(directory: WebDavPath): List<WebDavEntry> = withContext(NonCancellable) { started.complete(Unit); release.await(); emptyList() } }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            state.hydrate(); state.connectWebDav("Late", WebDavAccount("https://example.invalid", "synthetic-user", "synthetic-secret"))
            started.await(); state.lock(); release.complete(Unit); yield(); delay(40)
            assertFalse(state.busy); assertEquals(ProviderPage.CONNECTIONS, state.page); assertTrue(state.connections.webDav.isEmpty())
            assertTrue(vault.getProviderConnections().webDav.isEmpty())
        } finally { release.complete(Unit); vault.close() }
    }

    @Test fun nativeRemoteRecoveryMustBeVerifiedBeforeReplacingAndKeepsUnknownMarkers() = runBlocking {
        val dav = MemoryDav()
        val path = WebDavPath("vault.kdbx")
        val previous = "synthetic encrypted previous".encodeToByteArray()
        dav.objects[path] = previous.copyOf()
        var marker = false
        val source = RemoteKeePassSource(dav, path, { marker = true }, { marker = false }, {})
        val opened = source.read()
        dav.uncertain = true
        assertEquals(KeePassFailureCode.WRITE_UNCERTAIN, assertFailsWith<KeePassProviderException> {
            source.write(opened.revision, previous, "synthetic encrypted next".encodeToByteArray(), {})
        }.code)
        assertTrue(marker); assertEquals(0, dav.replaces); assertContentEquals(previous, dav.objects[path])
    }

    @Test fun nativeRemoteCasRetainsExactPreviousCiphertextAndRejectsConcurrentChange() = runBlocking {
        val dav = MemoryDav(); val path = WebDavPath("vault.kdbx")
        val before = "synthetic previous ciphertext".encodeToByteArray(); val after = "synthetic next ciphertext".encodeToByteArray()
        dav.objects[path] = before.copyOf()
        var pending = false
        val source = RemoteKeePassSource(dav, path, { pending = true }, { pending = false }, {})
        val opened = source.read()
        source.write(opened.revision, before, after, {})
        assertFalse(pending); assertContentEquals(after, dav.objects[path]); assertEquals(1, dav.replaces)
        assertContentEquals(before, dav.objects.entries.single { it.key.name.endsWith(".monica-recovery") }.value)
        val second = source.read(); dav.objects[path] = "concurrent ciphertext".encodeToByteArray()
        assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { source.write(second.revision, after, before, {}) }.code)
        assertContentEquals("concurrent ciphertext".encodeToByteArray(), dav.objects[path]); assertFalse(pending)
    }

    @Test fun bitwardenUnknownWriteIsFrozenBeforeRemoteSideEffectAndSyncCannotReconcile() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        val account = BitwardenVaultAccount("synthetic-account", "https://example.invalid", "https://example.invalid/identity", "https://example.invalid/api", "sample@example.invalid", "synthetic-device", "synthetic-access", vaultKeyBase64 = "synthetic-key")
        val view = BitwardenVaultView(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "{}", 1), emptyList(), emptyList())
        var creates = 0
        val backend = object : BitwardenVaultService by UnavailableBitwardenVaultService {
            override val available = true
            override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view)
            override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = view.copy(account = account, snapshot = snapshot)
            override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView {
                assertTrue("bitwarden:${account.providerIdentity()}" in vault.getProviderConnections().pendingWrites)
                creates++
                throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, account.copy(requiresReconciliation = true))
            }
            override suspend fun sync(account: BitwardenVaultAccount) = view
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, bitwarden = backend)
        try {
            state.hydrate(); state.loginBitwarden(account.vaultUrl, account.email, "synthetic-password"); state.settle()
            state.mutateBitwarden({ service, auth -> service.saveCipher(auth, BitwardenVaultCipherDraft(name = "Synthetic")) }); state.settle()
            assertTrue(state.writeFrozen); assertEquals(ProviderProblem.UNCERTAIN, state.problem)
            val saved = vault.getProviderConnections().bitwarden.single(); assertTrue(saved.account.requiresReconciliation)
            state.lock(); state.hydrate(); state.openBitwarden(saved); state.settle()
            state.mutateBitwarden({ service, auth -> service.saveCipher(auth, BitwardenVaultCipherDraft(name = "Duplicate")) }); state.settle(); assertEquals(1, creates)
            state.syncBitwarden(); state.settle(); assertTrue(state.writeFrozen); assertTrue(vault.getProviderConnections().bitwarden.single().account.requiresReconciliation)
            state.lock()
        } finally { vault.close() }
    }

    @Test fun missingOrUnrelatedUploadCannotClearColdPendingAndReaddingEndpointCannotBypassIt() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        val dav = MemoryDav().apply { uncertain = true }
        vault.create("synthetic-master")
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            state.hydrate(); state.connectWebDav("Original", WebDavAccount("https://example.invalid/root", "user", "old")); state.settle()
            state.backup("pending.mkv-backup"); state.settle()
            val pendingBytes = dav.objects.remove(WebDavPath("pending.mkv-backup"))!!
            dav.objects[WebDavPath("unrelated.mkv-backup")] = pendingBytes.copyOf()
            val id = state.connections.webDav.single().id
            state.lock(); state.hydrate()
            state.connectWebDav("Updated", WebDavAccount("https://example.invalid/root/", "user", "new")); state.settle()
            assertEquals(id, state.connections.webDav.single().id); assertTrue(state.writeFrozen)
            state.browse(WebDavPath.Root); state.settle(); state.acknowledgeReviewedWrites(); state.settle()
            assertTrue(state.writeFrozen); assertEquals(ProviderProblem.UNCERTAIN, state.problem)
            state.backup("duplicate.mkv-backup"); state.settle(); assertEquals(1, dav.creates)
            dav.objects[WebDavPath("pending.mkv-backup")] = pendingBytes
            state.acknowledgeReviewedWrites(); state.settle(); assertFalse(state.writeFrozen)
        } finally { state.lock(); vault.close() }
    }

    @Test fun coldReplacementReviewRequiresIntendedCiphertextAndExactRecoveryFile() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        val dav = MemoryDav(); vault.create("synthetic-master")
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            state.hydrate(); state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "user", "password")); state.settle()
            val key = state.activeKey
            val old = "old synthetic ciphertext".encodeToByteArray(); val next = "next synthetic ciphertext".encodeToByteArray()
            val intent = PendingWebDavWrite("replace", "vault.kdbx", expectedSha256 = providerSha256(old), newSha256 = providerSha256(next), recoveryPath = "vault.recovery")
            vault.saveProviderConnections(state.connections.copy(pendingWrites = setOf(key), pendingWebDavWrites = mapOf(key to intent)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val saved = state.connections.webDav.single(); state.lock(); state.hydrate(); state.openWebDav(saved); state.settle()
            dav.objects[WebDavPath("vault.kdbx")] = old
            state.acknowledgeReviewedWrites(); state.settle(); assertTrue(state.writeFrozen)
            dav.objects[WebDavPath("vault.kdbx")] = next
            state.acknowledgeReviewedWrites(); state.settle(); assertTrue(state.writeFrozen)
            dav.objects[WebDavPath("vault.recovery")] = next.copyOf()
            state.acknowledgeReviewedWrites(); state.settle(); assertTrue(state.writeFrozen)
            dav.objects[WebDavPath("vault.recovery")] = old
            state.acknowledgeReviewedWrites(); state.settle(); assertFalse(state.writeFrozen)
        } finally { state.lock(); vault.close() }
    }

    @Test fun clonedBitwardenAccountIdsStayIsolatedDuringUnknownWriteSyncAndForget() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO); vault.create("synthetic-master")
        fun account(url: String) = BitwardenVaultAccount("same-id", url, "$url/identity", "$url/api", "user@example.invalid", "device", "synthetic-access", vaultKeyBase64 = "synthetic-key")
        fun view(auth: BitwardenVaultAccount) = BitwardenVaultView(auth, BitwardenVaultSnapshot(auth.accountId, auth.vaultUrl, auth.email, "synthetic encrypted ${auth.vaultUrl}", 1), emptyList(), emptyList())
        val backend = object : BitwardenVaultService by UnavailableBitwardenVaultService {
            override val available = true
            override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view(account(vaultUrl)))
            override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView = throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT, account.copy(requiresReconciliation = true))
            override suspend fun sync(account: BitwardenVaultAccount) = view(account.copy(requiresReconciliation = false))
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, bitwarden = backend)
        try {
            state.hydrate(); state.loginBitwarden("https://a.invalid", "user@example.invalid", "synthetic"); state.settle()
            val original = state.connections.bitwarden.single()
            state.loginBitwarden("https://b.invalid", "user@example.invalid", "synthetic"); state.settle()
            state.mutateBitwarden({ service, auth -> service.saveCipher(auth, BitwardenVaultCipherDraft(name = "Synthetic")) }); state.settle()
            assertEquals(2, state.connections.bitwarden.size); assertEquals(original, state.connections.bitwarden.first { it.account.vaultUrl == "https://a.invalid" })
            assertEquals(setOf("bitwarden:${account("https://b.invalid").providerIdentity()}"), state.connections.pendingWrites)
            state.acknowledgeReviewedWrites(); state.settle(); assertTrue(state.writeFrozen)
            val key = state.activeKey; state.forget(key); state.settle(); assertEquals(2, state.connections.bitwarden.size)
            state.syncBitwarden(); state.settle(); state.forget(key); state.settle()
            assertEquals(2, state.connections.bitwarden.size); assertEquals(original, state.connections.bitwarden.first { it.account.vaultUrl == "https://a.invalid" }); assertTrue(state.writeFrozen)
        } finally { state.lock(); vault.close() }
    }

    @Test fun weakRevisionNativeFileAndSameDestinationMoveRefuseBeforeAnyPendingWrite() = runBlocking {
        val dav = object : MemoryDav() {
            override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead = super.read(file, maxBytes).let { it.copy(revision = it.revision.copy(etag = "W/\"weak\"")) }
        }
        val path = WebDavPath("vault.kdbx"); val bytes = "synthetic ciphertext".encodeToByteArray(); dav.objects[path] = bytes
        var markers = 0
        val source = RemoteKeePassSource(dav, path, { markers++ }, {}, {})
        val opened = source.read(); assertFalse(source.writable)
        assertEquals(KeePassFailureCode.READ_ONLY, assertFailsWith<KeePassProviderException> { source.write(opened.revision, bytes, bytes, {}) }.code)
        assertEquals(0, markers); assertEquals(0, dav.creates)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO); vault.create("synthetic-master")
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { dav })
        try {
            state.hydrate(); state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "user", "password")); state.settle()
            state.moveRemote(state.webDavEntries.single(), path); state.settle()
            assertTrue(state.connections.pendingWrites.isEmpty()); assertFalse(state.message)
        } finally { state.lock(); vault.close() }
    }

    private suspend fun ProviderWorkspaceState.settle() { withTimeout(10_000) { while (busy) delay(5) } }
}

internal open class MemoryDav : WebDavClient {
    val objects = linkedMapOf<WebDavPath, ByteArray>()
    var creates = 0; var replaces = 0; var uncertain = false
    override suspend fun list(directory: WebDavPath) = objects.filterKeys { it.parent == directory }.map { (path, bytes) -> WebDavEntry(path, path.name, false, bytes.size.toLong(), revision(bytes).etag) }
    override suspend fun read(file: WebDavPath, maxBytes: Int) = objects[file]?.let { WebDavRead(it.copyOf(), revision(it)) } ?: throw WebDavException(WebDavErrorKind.NOT_FOUND, "Missing")
    override suspend fun createDirectory(directory: WebDavPath) = Unit
    override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult {
        creates++
        if (file in objects) return WebDavWriteResult.Conflict
        objects[file] = bytes.copyOf()
        return if (uncertain) WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK) else WebDavWriteResult.Written(revision(bytes))
    }
    override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult {
        val original = objects[file] ?: return WebDavWriteResult.Conflict
        if (revision(original) != expected) return WebDavWriteResult.Conflict
        replaces++; objects[file] = bytes.copyOf(); return WebDavWriteResult.Written(revision(bytes))
    }
    override suspend fun remove(file: WebDavPath, expected: WebDavRevision): WebDavWriteResult = error("Unexpected delete")
    override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult = error("Unexpected move")
    private fun revision(bytes: ByteArray): WebDavRevision {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return WebDavRevision("\"$sha\"", sha, bytes.size.toLong())
    }
}
