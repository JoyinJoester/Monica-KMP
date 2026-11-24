package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** Heterogeneous rows: only P owns shared content; S and both decoys retain distinct bytes. */
internal class PasswordContentOwnerFixture : AutoCloseable {
    val directory = Files.createTempDirectory("monica-content-owner-").toFile()
    val file = File(directory, "vault.mkv")
    val blobs = BlockingBlobs(JvmFileAttachmentBlobStorage(File(directory, "attachments")))
    val service = newService()
    val gateway = FilesGateway()
    lateinit var initialEntries: List<VaultEntry>
    lateinit var p: VaultEntry
    lateinit var s: VaultEntry
    lateinit var state: VaultAppState
    val payloads = linkedMapOf<String, ByteArray>()
    fun newService() = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(10_000), blobs,
        workerContext = Dispatchers.IO.limitedParallelism(1))

    suspend fun seed(samePrivateValues: Boolean = false) {
        assertIs<VaultCreateResult.Success>(service.create(MASTER))
        service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
        suspend fun attachment(id: String, text: String): VaultAttachment {
            val bytes = text.encodeToByteArray(); payloads[id] = bytes
            val blob = service.putAttachmentContent(id, bytes)
            return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, "same-name.txt", "text/plain", blob.plaintextSize,
                sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        }
        val pFile = attachment("p-file", "PRIMARY SHARED FILE ONLY")
        val sFile = attachment("s-file", "SECONDARY PRIVATE FILE ONLY")
        val decoyFile = attachment("decoy-file", "UNRELATED SAME TITLE FILE")
        val foreignFile = attachment("foreign-file", "FOREIGN SAME GROUP FILE")
        val sourceFile = attachment("source-note-file", "PRIMARY EMBEDDED FILE ONLY")
        service.saveSecureItem(VaultSecureItem("source-note", VaultSecureItemType.NOTE, "Primary embedded note",
            note = VaultNoteData("PRIMARY EMBEDDED BODY"), attachments = listOf(sourceFile)), 2)
        val source = service.getSecureItems().single { it.id == "source-note" }
        val copied = service.prepareLocalEmbeddedWalletCopy(source, "fixture-draft", service.sessionGeneration, 2)
        payloads[copied.attachments.single().id] = payloads.getValue(sourceFile.id)
        service.saveSecureItem(VaultSecureItem("bound-p", VaultSecureItemType.NOTE, "Primary bound note", note = VaultNoteData("primary bound body")), 2)
        service.saveSecureItem(VaultSecureItem("bound-s", VaultSecureItemType.NOTE, "Secondary private bound note", note = VaultNoteData("secondary bound body")), 2)
        val embedded = assertIs<EmbeddedWalletContent.ReadResult.Available>(EmbeddedWalletContent.read(copied.snapshotJson)).snapshot
        val document = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.DOCUMENT, "Primary shared document",
            Json.encodeToJsonElement(VaultDocumentData(VaultDocumentType.ID_CARD, "PRIMARY-DOC-17", "Primary holder")).jsonObject)
        val block = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_KEY).edited("Primary API block", mapOf("key" to "PRIMARY-API-KEY", "url" to "https://primary.invalid.test"))
        val shared = PasswordContentBlocks.put(EmbeddedWalletContent.put(EmbeddedWalletContent.put(
            listOf(VaultCustomField("p-custom", "Primary shared field", "PRIMARY SHARED VALUE"), VaultCustomField("p-order", EntryContentFields.ORDER,
                "CUSTOM_FIELDS,ATTACHMENTS,NOTES,DOCUMENT,${PasswordContentBlocks.token(block.id)}")), embedded), document), block)
        val groups = listOf(ProjectCredentialGroup.Group(GROUP_P, "Primary account", "primary-user", listOf(ProjectCredentialGroup.Password(PASS_P, "Primary-Password!"))),
            ProjectCredentialGroup.Group(GROUP_S, "Secondary account", "secondary-user", listOf(ProjectCredentialGroup.Password(PASS_S, "Secondary-Password!"))))
        val entries = ProjectCredentialGroup.rows(groups).mapIndexed { index, row ->
            val primary = index == 0
            VaultEntry(if (primary) P else S, "Identical project title", row.username, row.password.value,
                notes = if (primary || samePrivateValues) "PRIMARY SHARED SHORT NOTE" else "SECONDARY PRIVATE SHORT NOTE", passwordGroupId = PROJECT,
                boundNoteId = if (primary || samePrivateValues) "bound-p" else "bound-s", attachments = if (primary) listOf(pFile) + copied.attachments else listOf(sFile),
                website = if (samePrivateValues) " https://same-before.invalid.test " else "",
                websites = if (samePrivateValues) listOf(" https://same-before.invalid.test ", " https://same-before.invalid.test ", "") else emptyList(),
                addressLine = if (samePrivateValues) " Same before street " else "",
                creditCardNumber = if (samePrivateValues) "4111111111111111" else "",
                customFields = ProjectCredentialGroup.put(if (primary) shared else listOf(VaultCustomField("s-custom", "Secondary private field", "SECONDARY PRIVATE VALUE")), row.metadata.forProject(PROJECT)),
                passwordHistory = if (primary) emptyList() else listOf(VaultPasswordHistoryEntry("s-history", "Secondary-History!", 1)),
                createdAtEpochMillis = 1, updatedAtEpochMillis = if (primary) 2 else 3)
        }
        service.savePasswordProject(entries, emptySet(), 4, expectedEntries = emptyList(), attachmentDraftOwners = mapOf(P to "fixture-draft"))
        p = service.getAll().single { it.id == P }; s = service.getAll().single { it.id == S }
        service.upsert(p.copy(id = "same-title-decoy", username = "decoy-user", passwordGroupId = null, customFields = emptyList(), attachments = listOf(decoyFile)))
        service.upsert(p.copy(id = "same-group-foreign", username = "foreign-user", keepassDatabaseId = 99,
            customFields = p.customFields.filter { it.title == ProjectCredentialGroup.FIELD }, attachments = listOf(foreignFile)))
        initialEntries = service.getAll()
        service.lock()
    }

    suspend fun open(scope: CoroutineScope): VaultAppState {
        state = VaultAppState(service, scope, { 50L }, fileGateway = gateway)
        state.initialize(); await { state.isInitialized }; state.unlock(MASTER); await { !state.isBusy }
        assertTrue(state.isUnlocked); state.select(S)
        return state
    }
    fun scope() = resolvePasswordDetailScope(state.entries.single { it.id == S }, state.entries)
    fun snapshot() = directory.walkTopDown().filter(File::isFile).associate { it.relativeTo(directory).path to it.readBytes() }
    fun assertFiles(expected: Map<String, ByteArray>) {
        val actual = snapshot(); assertEquals(expected.keys, actual.keys)
        expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
    }
    suspend fun coldEntries(): List<VaultEntry> {
        val cold = newService()
        return try {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            cold.getAll()
        } finally { cold.close() }
    }
    suspend fun assertPayloads() {
        val cold = newService()
        try {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            val active = cold.getAll().filterNot { it.isDeleted }.flatMap { it.attachments }.map { it.id }.toSet()
            payloads.filterKeys { it in active }.forEach { (id, expected) ->
                val actual = cold.readAttachmentContent(id)
                try { assertContentEquals(expected, actual, id) } finally { actual.fill(0) }
            }
        } finally { cold.close() }
    }
    override fun close() {
        blobs.release.complete(Unit); gateway.release.complete(Unit); service.close()
        check(directory.name.startsWith("monica-content-owner-")); directory.deleteRecursively()
    }
    class BlockingBlobs(private val delegate: AttachmentBlobStorage) : AttachmentBlobStorage by delegate {
        var blocked = false
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        override suspend fun read(attachmentId: String): ByteArray? {
            if (blocked) { entered.complete(Unit); release.await() }
            return delegate.read(attachmentId)
        }
    }
    class FilesGateway : ExchangeFileGateway {
        var blockOpen = false
        var next: ExchangeFile? = null
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val saved = mutableListOf<Pair<String, ByteArray>>()
        var savedBuffer: ByteArray? = null
        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? {
            if (blockOpen) { entered.complete(Unit); release.await() }
            return next.also { next = null }
        }
        override suspend fun save(request: ExchangeSaveRequest): String {
            saved += request.suggestedName to request.bytes.copyOf(); savedBuffer = request.bytes
            return "synthetic-memory"
        }
    }
    companion object {
        const val MASTER = "Content-Owner-Synthetic-Master!"
        const val P = "owner-P"
        const val S = "navigation-S"
        const val PROJECT = "91000000-0000-4000-8000-000000000001"
        const val GROUP_P = "92000000-0000-4000-8000-000000000001"
        const val GROUP_S = "92000000-0000-4000-8000-000000000002"
        const val PASS_P = "93000000-0000-4000-8000-000000000001"
        const val PASS_S = "93000000-0000-4000-8000-000000000002"
        suspend fun await(done: () -> Boolean) = withTimeout(20_000) { while (!done()) delay(5) }
    }
}
