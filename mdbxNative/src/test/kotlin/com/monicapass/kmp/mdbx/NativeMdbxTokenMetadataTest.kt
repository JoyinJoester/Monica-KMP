package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.*
import kotlin.test.*
import uniffi.mdbx_ffi.*

class NativeMdbxTokenMetadataTest {
    private val password = "native-token-synthetic-password"
    @Test fun fieldsFavoritesAndAttachmentsAreOneGuardedCommitAndRecoveryRemainsIndependent() = runBlocking {
        val root = Files.createTempDirectory("monica-token-native-")
        val path = root.resolve("token.mdbx")
        val session = NativeMdbxSession(path, "synthetic-token")
        val folder = UUID.randomUUID().toString(); val id = UUID.randomUUID().toString(); val asset = UUID.randomUUID().toString()
        // Native labels canonicalize object-key order, while preserving array order and values.
        val metadata = """{"custom_fields":[{"id":11,"protected":true,"title":"same","value":"first-secret","vendor":true},{"id":12,"protected":false,"title":"same","value":"second"}],"notes":"saved","schema":"monica.api-token.fields.v1"}"""
        try {
            val empty = session.create(password)
            val saved = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "API"),
                MdbxWriteCommand.CreateEntry(id, folder, "api-token", "gitlab-work", """{"schema":"monica.gateway.credential.v1","provider":"gitlab","api_base":"https://gitlab.com/api/v4/","token":"synthetic-token-123456"}""")) +
                NativeMdbxTokenMetadataStore.commands(id, folder, null, metadata, true),
                listOf(MdbxAttachmentBatchCommand.Create(asset, folder, id, "scope.txt", "text/plain", "synthetic attachment".encodeToByteArray())))
            val fields = session.apiTokenMetadata(id, saved.revision)
            assertEquals(metadata, fields.payload); assertTrue(fields.favorite)
            assertFalse(fields.toString().contains("first-secret"))
            val detail = session.reveal(id, saved.revision)
            assertEquals("synthetic attachment", session.attachment(saved.revision, detail.attachments.single()).decodeToString())
            val edited = session.write(saved.revision, listOf(MdbxWriteCommand.UpdateEntry(id, folder, "api-token", "renamed", detail.payload)) +
                NativeMdbxTokenMetadataStore.commands(id, folder, fields, metadata.replace("saved", "updated"), false))
            assertFalse(session.apiTokenMetadata(id, edited.revision).favorite)
            val recovery = NativeMdbxSession(Path.of(edited.recoveryPath), "independent")
            try {
                val revision = recovery.open(password)
                assertTrue(recovery.apiTokenMetadata(id, revision).favorite)
                assertEquals(metadata, recovery.apiTokenMetadata(id, revision).payload)
                assertEquals("synthetic attachment", recovery.attachment(revision, recovery.reveal(id, revision).attachments.single()).decodeToString())
            } finally { recovery.close() }
            assertFalse(Files.readAllBytes(path).toString(Charsets.ISO_8859_1).contains("first-secret"))
        } finally { session.close() }
        Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }

    @Test fun failedAttachmentRollsBackTokenAndLabelsAndAmbiguousMetadataIsRejected() = runBlocking {
        val root = Files.createTempDirectory("monica-token-rollback-")
        val path = root.resolve("token.mdbx"); val session = NativeMdbxSession(path, "synthetic-token")
        val folder = UUID.randomUUID().toString(); val id = UUID.randomUUID().toString()
        try {
            val empty = session.create(password)
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "API")))
            assertFailsWith<NativeMdbxException> {
                session.write(seeded.revision, listOf(MdbxWriteCommand.CreateEntry(id, folder, "api-token", "work", "{}")) +
                    NativeMdbxTokenMetadataStore.commands(id, folder, null, "{\"schema\":\"monica.api-token.fields.v1\",\"notes\":\"new\"}", true),
                    listOf(MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), folder, UUID.randomUUID().toString(), "missing.txt", null, byteArrayOf(1))))
            }
            val fresh = session.open(password)
            assertTrue(session.objects(folder, fresh).items.isEmpty())
            openVault(path.toString(), password, "raw-check").use { vault ->
                assertTrue(vault.listObjectLabelSummaries(folder, 100u, null).items.isEmpty())
                vault.createEntry(folder, "api-token", "ambiguous", "{}").let { token ->
                    val commands = (1..2).flatMap {
                        NativeMdbxTokenMetadataStore.commands(token.entryId, folder, null, "{\"schema\":\"monica.api-token.fields.v1\",\"notes\":\"$it\"}", false)
                    }
                    vault.executeWriteOperation(UUID.randomUUID().toString(), "ambiguous-fixture", commands)
                }
            }
            val observed = session.collections().revision
            val item = session.objects(folder, observed).items.single()
            assertEquals(NativeMdbxFailure.UNSUPPORTED, assertFailsWith<NativeMdbxException> { session.apiTokenMetadata(item.id, observed) }.reason)
        } finally { session.close() }
        Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }
}
