package com.monicapass.kmp.presentation

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.Meta
import app.keemobile.kotpass.models.DatabaseContent
import app.keemobile.kotpass.models.XmlContext
import app.keemobile.kotpass.xml.XmlContentParser
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.test.*

internal class RecordingKeePassSteamSource(path: java.nio.file.Path) : KeePassSource {
        val native = JvmLocalKeePassSource(path.toString())
        var writes = 0
        var failWrite = false
        var reading: CompletableDeferred<Unit>? = null
        var release: CompletableDeferred<Unit>? = null
        var allowWrites = true
        var afterWrite: (() -> Unit)? = null
        override val writable get() = allowWrites
        override suspend fun read(): KeePassSourceSnapshot {
            val signal = reading; val gate = release
            signal?.complete(Unit)
            gate?.let { withContext(NonCancellable) { it.await() } }
            return native.read()
        }
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            if (failWrite) throw KeePassProviderException(KeePassFailureCode.IO_ERROR)
            return native.write(expectedRevision, previousBytes, newBytes, ensureActive).also { writes++; afterWrite?.invoke() }
        }
}

internal class KeePassSteamFixture(
    authentication: com.monicapass.kmp.steam.SteamAuthenticationService = com.monicapass.kmp.steam.UnavailableSteamAuthenticationService,
    community: com.monicapass.kmp.steam.SteamCommunityService = com.monicapass.kmp.steam.UnavailableSteamCommunityService,
    rawData: String? = null,
    mdbxGateway: com.monicapass.kmp.providers.mdbx.MdbxWorkspaceGateway = com.monicapass.kmp.providers.mdbx.UnavailableMdbxWorkspaceGateway,
    recovery: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
    bitwarden: com.monicapass.kmp.providers.bitwarden.BitwardenVaultService = com.monicapass.kmp.providers.bitwarden.UnavailableBitwardenVaultService,
) : AutoCloseable {
    val root = Files.createTempDirectory("monica-keepass-steam-")
    val path = root.resolve("synthetic.kdbx")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val blobs = MemoryAttachmentBlobStorage()
    val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), attachmentStorage = blobs, workerContext = Dispatchers.IO)
    val source = RecordingKeePassSteamSource(path)
    private val gateway = object : LocalKeePassGateway {
        override val available = true
        override suspend fun choose(create: Boolean) = LocalKeePassSelection("Synthetic", path.toString(), source)
        override fun source(location: String): KeePassSource = source
    }
    val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway, backupPayloadStore = recovery, bitwardenVaultService = bitwarden,
        steamAuthenticationService = authentication, steamCommunityService = community, mdbxGateway = mdbxGateway)
    val state get() = app.providers
    val raw = rawData ?: """{"steamid":"76561198000000001","account_name":"synthetic","monica_display_name":"Steam sample","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","identity_secret":"synthetic-identity-secret","vendor":{"large":9007199254740993}}"""
    val local: VaultSecureItem
    init {
        val credentials = Credentials.from(EncryptedValue.fromString("native-master"))
        val db = KeePassDatabase.Ver4x.create("Root", Meta(name = "Synthetic"), credentials).let {
            it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())))
        }
        Files.write(path, ByteArrayOutputStream().also { db.encode(it) }.toByteArray())
        local = runBlocking {
            vault.create("local-master")
            val item = vault.upsertLocalSteamImport(SteamMaFileParser.parse(raw.encodeToByteArray(), "sample.maFile"), emptyList(), vault.sessionGeneration, 1)
            state.hydrate(); item
        }
        app.desktopWorkspace.enabled = true; state.show(); state.chooseKeePass(false, "Synthetic", "native-master"); settle()
        check(state.keepassWorkspace != null) { state.problem.toString() }
    }
    fun settle() = runBlocking { withTimeout(20_000) { while (state.busy) delay(5) } }
    fun copyIn() { state.chooseLocalSteam(); settle(); state.copyLocalSteam(local); settle(); check(state.problem == null) { state.problem.toString() } }
    fun select() { state.selectKeePassEntry(state.keepassWorkspace!!.entries.single().id); settle() }
    fun reviewOut() { select(); state.reviewNativeSteam(); settle(); check(state.nativeSteamCopy != null) { state.problem.toString() } }
    fun injectXml(rewrite: (String) -> String) {
        val credentials = Credentials.from(EncryptedValue.fromString("native-master"))
        val parser = NativeKeePassXmlParser(mutableSetOf())
        val db = KeePassDatabase.decode(Files.newInputStream(path), credentials, contentParser = parser)
        val writer = object : XmlContentParser by parser {
            override fun marshalContent(context: XmlContext.Encode, content: DatabaseContent, pretty: Boolean): String {
                val original = parser.marshalContent(context, content, pretty)
                return rewrite(original).also { check(it != original) }
            }
        }
        Files.write(path, ByteArrayOutputStream().also { db.encode(it, writer) }.toByteArray())
    }
    override fun close() {
        source.release?.complete(Unit)
        state.lock(); scope.cancel(); vault.close()
        check(root.fileName.toString().startsWith("monica-keepass-steam-")); root.toFile().deleteRecursively()
    }
}

class KeePassSteamCopyStateTest {
    @Test fun roundTripRetainsLocalSourceNativeSourceAndVendorJson() = runBlocking {
        KeePassSteamFixture().use { f ->
            val original = Files.readAllBytes(f.path)
            f.copyIn(); assertEquals(1, f.source.writes); assertEquals(f.local, f.vault.getSecureItems().single())
            val saved = f.state.connections.localKeePass.single()
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle(); assertNull(f.state.problem)
            f.reviewOut()
            val nativeBefore = Files.readAllBytes(f.path)
            f.state.copyNativeSteam(); f.settle(); assertNull(f.state.problem); assertTrue(f.state.message)
            val returned = f.vault.getSecureItems().single()
            assertEquals(f.local.id, returned.id); assertTrue(returned.authenticator!!.steamRawJson.contains("9007199254740993"))
            assertContentEquals(nativeBefore, Files.readAllBytes(f.path)); assertEquals(1, f.source.writes)
            assertFalse(original.contentEquals(nativeBefore))
            f.state.lock(); assertNull(f.state.localSteamSources); assertNull(f.state.nativeSteamCopy)
        }
    }
    @Test fun changedLocalSourceAndChangedTargetCannotWriteReviewedCopy() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.state.chooseLocalSteam(); f.settle()
            f.vault.saveSecureItem(f.local.copy(title = "Edited after review"), 2)
            f.state.copyLocalSteam(f.local); f.settle()
            assertEquals(ProviderProblem.CONFLICT, f.state.problem); assertEquals(0, f.source.writes)
            assertTrue(f.state.keepassWorkspace!!.entries.isEmpty())
        }
        KeePassSteamFixture().use { f ->
            f.state.chooseLocalSteam(); f.settle(); f.state.selectedGroup = "changed-target"
            f.state.copyLocalSteam(f.local); f.settle(); assertEquals(0, f.source.writes)
        }
    }
    @Test fun writeFailurePreservesOriginalEncryptedFileAndLocalAccount() = runBlocking {
        KeePassSteamFixture().use { f ->
            val original = Files.readAllBytes(f.path)
            f.state.chooseLocalSteam(); f.settle(); f.source.failWrite = true
            f.state.copyLocalSteam(f.local); f.settle()
            assertEquals(ProviderProblem.FAILED, f.state.problem); assertFalse(f.state.message)
            assertEquals(f.local, f.vault.getSecureItems().single()); assertContentEquals(original, Files.readAllBytes(f.path))
            assertTrue(f.state.keepassWorkspace!!.entries.isEmpty()); assertEquals(0, f.source.writes)
        }
    }
    @Test fun externalNativeChangeAfterReviewCannotReplaceLocalAccount() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.copyIn(); f.reviewOut(); val before = f.vault.getSecureItems()
            val changed = Files.readAllBytes(f.path).also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            Files.write(f.path, changed)
            f.state.copyNativeSteam(); f.settle()
            assertEquals(ProviderProblem.CONFLICT, f.state.problem); assertFalse(f.state.message)
            assertEquals(before, f.vault.getSecureItems()); assertContentEquals(changed, Files.readAllBytes(f.path))
        }
    }
    @Test fun localChangesAfterNativeReviewArePreserved() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.copyIn(); f.reviewOut()
            val edited = f.local.copy(title = "Local edit during review")
            f.vault.saveSecureItem(edited, 2); val before = f.vault.getSecureItems()
            f.state.copyNativeSteam(); f.settle()
            assertEquals(ProviderProblem.FAILED, f.state.problem); assertFalse(f.state.message)
            assertEquals(before, f.vault.getSecureItems()); assertEquals(1, f.source.writes)
        }
    }
    @Test fun cancelBackgroundAndLockRevokeSlowCopyWithoutResidualWrite() = runBlocking {
        for (action in listOf("cancel", "background", "lock")) KeePassSteamFixture().use { f ->
            f.state.chooseLocalSteam(); f.settle(); val before = Files.readAllBytes(f.path)
            f.source.reading = CompletableDeferred(); f.source.release = CompletableDeferred()
            f.state.copyLocalSteam(f.local)
            withTimeout(10_000) { f.source.reading!!.await() }
            when (action) { "cancel" -> f.state.closeSteamCopy(); "background" -> f.state.suspendForBackground(); else -> f.state.lock() }
            assertNull(f.state.localSteamSources); assertNull(f.state.nativeSteamCopy)
            f.source.release!!.complete(Unit); f.settle()
            delay(100)
            assertEquals(0, f.source.writes); assertContentEquals(before, Files.readAllBytes(f.path)); assertFalse(f.state.message)
        }
    }
    @Test fun canceledNativeReadNeverPublishesLateReview() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.copyIn(); f.select(); f.source.reading = CompletableDeferred(); f.source.release = CompletableDeferred()
            f.state.reviewNativeSteam(); withTimeout(10_000) { f.source.reading!!.await() }
            f.state.closeSteamCopy(); f.source.release!!.complete(Unit); f.settle()
            assertNull(f.state.nativeSteamCopy); assertNull(f.state.localSteamSources); assertFalse(f.state.message); assertEquals(1, f.source.writes)
        }
    }
    @Test fun cancelBackgroundAndLockPreventLateNativeCopyIntoLocalVault() = runBlocking {
        for (action in listOf("cancel", "background", "lock")) KeePassSteamFixture().use { f ->
            f.copyIn(); f.reviewOut(); val before = f.vault.getSecureItems()
            f.source.reading = CompletableDeferred(); f.source.release = CompletableDeferred()
            f.state.copyNativeSteam(); withTimeout(10_000) { f.source.reading!!.await() }
            when (action) { "cancel" -> f.state.closeSteamCopy(); "background" -> f.state.suspendForBackground(); else -> f.state.lock() }
            f.source.release!!.complete(Unit); f.settle(); delay(100)
            assertNull(f.state.nativeSteamCopy); assertFalse(f.state.message)
            assertEquals(before, f.vault.getSecureItems()); assertEquals(1, f.source.writes)
        }
    }
    @Test fun canceledOldCopyCannotCancelUnrelatedReopenOrClearItsOwner() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.copyIn(); f.reviewOut(); val saved = f.state.connections.localKeePass.single()
            val oldStarted = CompletableDeferred<Unit>(); val oldRelease = CompletableDeferred<Unit>()
            f.source.reading = oldStarted; f.source.release = oldRelease
            f.state.copyNativeSteam(); withTimeout(10_000) { oldStarted.await() }
            f.state.suspendForBackground(); f.state.resumeAfterBackground()
            val reopenStarted = CompletableDeferred<Unit>(); val reopenRelease = CompletableDeferred<Unit>()
            f.source.reading = reopenStarted; f.source.release = reopenRelease
            f.state.openSavedKeePass(saved, "native-master"); withTimeout(10_000) { reopenStarted.await() }
            f.state.closeSteamCopy(); oldRelease.complete(Unit); reopenRelease.complete(Unit); f.settle()
            f.source.reading = null; f.source.release = null
            f.select(); assertNull(f.state.problem); assertNotNull(f.state.keepassDetail)
            assertNull(f.state.nativeSteamCopy); assertEquals(1, f.source.writes)
        }
    }
    @Test fun duplicateOrUnknownNativeXmlCannotOpenSteamCopyEvenIfProjectedMarkerLooksValid() = runBlocking {
        val injections: List<(String) -> String> = listOf(
            { it.replace("<Entry>", "<Entry><String><Key>Monica.Type</Key><Value>steam_mafile_pending_v1</Value></String>") },
            { it.replace("</Entry>", "<PluginPayload>unknown</PluginPayload></Entry>") },
        )
        for (injection in injections) KeePassSteamFixture().use { f ->
            f.copyIn(); val saved = f.state.connections.localKeePass.single()
            f.injectXml(injection); val before = Files.readAllBytes(f.path)
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle(); f.select()
            assertFalse(f.state.keepassWorkspace!!.writable)
            assertTrue(KeePassSteamPayload.isReadable(f.state.keepassDetail!!))
            assertFalse(f.state.nativeSteamCopyAvailable)
            f.state.reviewNativeSteam(); f.settle(); assertNull(f.state.nativeSteamCopy)
            assertContentEquals(before, Files.readAllBytes(f.path)); assertEquals(1, f.source.writes)
        }
    }
    @Test fun readonlyFileCanStillCopyValidatedSteamAccountBackToLocalVault() = runBlocking {
        KeePassSteamFixture().use { f ->
            f.copyIn(); val saved = f.state.connections.localKeePass.single(); f.source.allowWrites = false
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle(); f.reviewOut()
            assertEquals(setOf(KeePassReadOnlyReason.SOURCE_READ_ONLY), f.state.keepassWorkspace!!.readOnlyReasons)
            f.state.copyNativeSteam(); f.settle(); assertNull(f.state.problem); assertTrue(f.state.message)
            assertEquals(1, f.source.writes); assertEquals(f.local.id, f.vault.getSecureItems().single().id)
        }
    }
}
