package com.monicapass.kmp.providers

import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*
import java.nio.file.Files

class PasswordFilterProviderTest {
    @Test fun androidMetadataNamesRecognizeLinkedItemsAndCredentialKinds() {
        val facts = passwordFilterFacts(mapOf("MonicaIsFavorite" to "true", "MonicaTotpData" to "synthetic",
            "MonicaPasskeyBindings" to "synthetic-binding", "MonicaBoundNoteUuid" to "note",
            "MonicaLoginType" to "WIFI"), attachments = true, uncategorized = false, favorite = false)
        assertTrue(facts.favorite && facts.twoFa && facts.passkey && facts.boundNote && facts.attachments)
        assertEquals("WIFI", facts.type)
        assertFalse(facts.local || facts.uncategorized)
    }

    @Test fun passwordListIncludesAutoTypeDisabledLoginsButExcludesTypedAndArchivedEntries() = runBlocking<Unit> {
        val path = Files.createTempDirectory("filter-native-policy-").resolve("synthetic.kdbx")
        val native = JvmNativeKeePassSession(JvmLocalKeePassSource(path.toString()))
        try {
            var view = native.create("Synthetic", KdbxCredentials("test-native-password"))
            val root = view.groups.single()
            view = native.updateGroupOptions(root.id, root.name, root.notes,
                root.options.copy(autoType = NativeKeePassPolicy.DISABLED), view.revision)
            suspend fun add(title: String, extra: List<NativeKeePassField> = emptyList()) {
                view = native.createEntry(root.id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", title, false),
                    NativeKeePassField("Password", "synthetic", true)) + extra))
            }
            add("Visible")
            add("Archived", listOf(NativeKeePassField("MonicaIsArchived", "true", false)))
            add("Note", listOf(NativeKeePassField("MonicaItemType", "NOTE", false)))
            val source = keepassLoginSource("keepass:policy", "Synthetic", native, view) { true }
            assertTrue(source.summaries().isEmpty())
            assertEquals(listOf("Visible"), source.passwordSummaries(false).map { it.title })
            assertEquals(listOf("Visible"), source.passwordSummaries(true).map { it.title })
        } finally { native.lock() }
    }

    @Test fun encryptedKeePassFolderAndFlagsPreserveBytesAndRevokeOnRevisionChange() = runBlocking<Unit> {
        val directory = Files.createTempDirectory("filter-keepass-")
        val path = directory.resolve("synthetic.kdbx")
        val native = JvmNativeKeePassSession(JvmLocalKeePassSource(path.toString()))
        try {
            var view = native.create("Synthetic", KdbxCredentials("test-native-password"))
            view = native.createGroup(view.rootGroupId, "Empty")
            val empty = view.groups.single { it.name == "Empty" }
            view = native.createGroup(view.rootGroupId, "Entries")
            val folder = view.groups.single { it.name == "Entries" }
            view = native.createEntry(folder.id, NativeKeePassEntryPatch(listOf(
                NativeKeePassField("Title", "Synthetic login", false), NativeKeePassField("UserName", "alice", false),
                NativeKeePassField("Password", "secret-should-not-appear-in-summary", true),
                NativeKeePassField("Notes", "Only presence is retained", true),
                NativeKeePassField("otp", "otpauth://totp/example?secret=JBSWY3DPEHPK3PXP", true))))
            var live = true
            val source = keepassLoginSource("keepass:one", "Synthetic", native, view) { live }
            val before = Files.readAllBytes(path)
            assertTrue(source.folders().any { it.id == empty.id })
            val row = source.passwordSummaries().single()
            assertEquals(folder.id, row.folderId); assertTrue(row.facts.notes); assertTrue(row.facts.twoFa)
            assertFalse(row.facts.local); assertFalse(row.facts.uncategorized)
            assertContentEquals(before, Files.readAllBytes(path))
            native.updateEntry(row.id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Changed", false))))
            assertFails { source.passwordSummaries() }
            live = false
            assertFails { source.folders() }; assertFails { source.passwordSummaries() }
        } finally { native.lock() }
    }

    @Test fun realMdbxIncludesEmptyFoldersAndReadsOnlyTransientFilterMetadata() = runBlocking<Unit> {
        val root = Files.createTempDirectory("filter-mdbx-")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val secrets = object : SecureSecretStore {
            val entries = mutableMapOf<String, ByteArray>()
            override suspend fun get(alias: String) = entries[alias]?.copyOf()
            override suspend fun put(alias: String, secret: ByteArray) { entries[alias] = secret.copyOf() }
            override suspend fun contains(alias: String) = alias in entries
            override suspend fun delete(alias: String) { entries.remove(alias)?.fill(0) }
        }
        val path = root.resolve("synthetic.mdbx")
        val session = NativeMdbxWorkspaceSession(path, DesktopMdbxJournalAccess(local, root.resolve("install"), secrets))
        try {
            local.create("filter-master"); var revision = session.open("filter-master", null, true, false)
            suspend fun accept(result: MdbxWriteResult) { revision = result.revision; result.operation?.let { session.acknowledgeOperation(it) } }
            accept(session.write(revision, MdbxChange.Folder(title = "Empty")))
            accept(session.write(revision, MdbxChange.Folder(title = "Items")))
            val folder = session.folders(expected = revision).items.single { it.title == "Items" }
            val payload = """{"username":"alice","password_plain":"secret","website":"https://example.invalid","notes":"present","isFavorite":true,"authenticator_key":"JBSWY3DPEHPK3PXP"}"""
            accept(session.write(revision, MdbxChange.Entry(folder = folder.id, type = "login", title = "Synthetic login", payload = payload)))
            var live = true
            val source = mdbxLoginSource(SavedMdbxConnection(path.toString(), "Synthetic"), session, revision) { live }
            val before = Files.readAllBytes(path)
            assertEquals(setOf("Empty", "Items"), source.folders().map { it.name }.toSet())
            val row = source.passwordSummaries().single()
            assertTrue(row.facts.favorite && row.facts.notes && row.facts.twoFa)
            assertEquals("alice", row.username); assertEquals(folder.id, row.folderId)
            assertContentEquals(before, Files.readAllBytes(path))
            assertTrue(source.summaries().single().urls.isEmpty())
            accept(session.write(revision, MdbxChange.Folder(title = "Changed")))
            assertFails { source.passwordSummaries() }
            live = false; assertFails { source.folders() }
        } finally { session.lock(); local.close() }
    }

    @Test fun lateMetadataAndFolderResultsCannotOutliveAuthorization() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>(); var live = true
        val source = NativeLoginSource(ProviderSearchKind.BITWARDEN, "identity", "Same name", { live }, { emptyList() }, { null },
            filterList = { started.complete(Unit); finish.await(); listOf(LoginSummary("id", "Title", "", emptyList())) })
        val read = async { runCatching { source.passwordSummaries() } }
        started.await(); live = false; finish.complete(Unit)
        assertTrue(read.await().isFailure)
        assertFails { source.folders() }
        assertEquals("bitwarden:identity", source.sourceKey)
    }
}
