package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.*

class NativeMdbxTokenCollectionTest {
    private fun id() = UUID.randomUUID().toString()
    @Test fun paginationAndFavoritesUseSummariesEvenWhenFieldDisclosureIsUnsupported() = runBlocking {
        val root = Files.createTempDirectory("mdbx-collection-summary-")
        val path = root.resolve("tokens.mdbx"); val session = NativeMdbxSession(path, "collection-synthetic")
        val folder = id(); val ids = (1..105).map { id() }
        try {
            val empty = session.create("synthetic-master")
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "API")) + ids.mapIndexed { i, id ->
                MdbxWriteCommand.CreateEntry(id, folder, "api-token", "token-$i", "{\"token\":\"hidden-$i\"}")
            } + listOf(MdbxWriteCommand.CreateEntry(id(), folder, "login", "excluded", "{}")))
            // Two FIELDS labels deliberately make detail editing unsupported. Collection presentation still works.
            val prepared = session.write(seeded.revision, (1..2).flatMap {
                NativeMdbxTokenMetadataStore.commands(ids.first(), folder, null, "{\"notes\":\"secret-$it\"}", false)
            })
            assertEquals(NativeMdbxFailure.UNSUPPORTED, assertFailsWith<NativeMdbxException> {
                session.apiTokenMetadata(ids.first(), prepared.revision)
            }.reason)
            val first = session.apiTokens(folder, prepared.revision)
            assertEquals(100, first.items.size); assertNotNull(first.cursor)
            val second = session.apiTokens(folder, prepared.revision, first.cursor)
            assertEquals(5, second.items.size); assertNull(second.cursor)
            assertEquals(ids.toSet(), (first.items + second.items).map { it.item.id }.toSet())
            val target = session.apiTokenSummaries(prepared.revision, listOf(ids.first())).single()
            val changed = session.changeApiTokens(prepared.revision, listOf(target.item), favorite = true)
            assertTrue(session.apiTokenSummaries(changed.revision, listOf(ids.first())).single().favorite)
            assertFalse(Files.readAllBytes(path).toString(Charsets.ISO_8859_1).contains("secret-1"))
        } finally { session.close() }
    }

    @Test fun batchFavoriteAndTrashPreserveFieldsAttachmentsAndVerifiedRecovery() = runBlocking {
        val root = Files.createTempDirectory("mdbx-collection-batch-"); val path = root.resolve("tokens.mdbx")
        val session = NativeMdbxSession(path, "collection-synthetic"); val folder = id(); val ids = listOf(id(), id())
        val fields = "{\"notes\":\"retain-secret\",\"schema\":\"monica.api-token.fields.v1\"}"
        try {
            val empty = session.create("synthetic-master")
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "API")) + ids.flatMap {
                listOf(MdbxWriteCommand.CreateEntry(it, folder, "api-token", "work", "{\"token\":\"synthetic\"}")) +
                    NativeMdbxTokenMetadataStore.commands(it, folder, null, fields, false)
            }, listOf(MdbxAttachmentBatchCommand.Create(id(), folder, ids.first(), "scope.txt", "text/plain", byteArrayOf(1,2,3))))
            val targets = session.apiTokens(folder, seeded.revision).items.map { it.item }
            val favorite = session.changeApiTokens(seeded.revision, targets, favorite = true)
            assertTrue(session.apiTokens(folder, favorite.revision).items.all { it.favorite })
            assertEquals(fields, session.apiTokenMetadata(ids.first(), favorite.revision).payload)
            val detail = session.reveal(ids.first(), favorite.revision)
            assertContentEquals(byteArrayOf(1,2,3), session.attachment(favorite.revision, detail.attachments.single()))
            val trashed = session.changeApiTokens(favorite.revision, session.apiTokens(folder, favorite.revision).items.map { it.item }, restore = false)
            assertTrue(session.apiTokens(folder, trashed.revision).items.isEmpty())
            val deleted = session.apiTokens(folder, trashed.revision, deleted = true).items
            assertEquals(2, deleted.size)
            val recovery = NativeMdbxSession(Path.of(trashed.recoveryPath), "independent-recovery")
            try {
                val revision = recovery.open("synthetic-master")
                assertEquals(2, recovery.apiTokens(folder, revision).items.size)
                assertEquals(fields, recovery.apiTokenMetadata(ids.first(), revision).payload)
            } finally { recovery.close() }
            val restored = session.changeApiTokens(trashed.revision, deleted.map { it.item }, restore = true)
            assertTrue(session.apiTokens(folder, restored.revision).items.all { it.favorite })
            assertContentEquals(byteArrayOf(1,2,3), session.attachment(restored.revision, session.reveal(ids.first(), restored.revision).attachments.single()))
            session.lock()
            val cold = session.open("synthetic-master")
            assertEquals(2, session.apiTokens(folder, cold).items.size)
        } finally { session.close() }
    }

    @Test fun staleExternalWriterAndInvalidLaterTargetCannotPartiallyFavorite() = runBlocking {
        val root = Files.createTempDirectory("mdbx-collection-conflict-"); val path = root.resolve("tokens.mdbx")
        val session = NativeMdbxSession(path, "collection-synthetic"); val folder = id(); val ids = listOf(id(), id())
        try {
            val empty = session.create("synthetic-master")
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "API")) + ids.map {
                MdbxWriteCommand.CreateEntry(it, folder, "api-token", "work", "{}")
            })
            val targets = session.apiTokens(folder, seeded.revision).items.map { it.item }
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> {
                session.changeApiTokens(seeded.revision, listOf(targets[0], targets[1].copy(title = "wrong")), favorite = true)
            }.reason)
            assertTrue(session.apiTokens(folder, seeded.revision).items.none { it.favorite })
            openVault(path.toString(), "synthetic-master", "external-writer").use { it.updateEntry(folder, ids.last(), "api-token", "externally-renamed", "{}") }
            assertEquals(NativeMdbxFailure.CHANGED, assertFailsWith<NativeMdbxException> {
                session.changeApiTokens(seeded.revision, targets, favorite = true)
            }.reason)
            val observed = session.collections().revision
            assertTrue(session.apiTokens(folder, observed).items.none { it.favorite })
        } finally { session.close() }
    }
}
