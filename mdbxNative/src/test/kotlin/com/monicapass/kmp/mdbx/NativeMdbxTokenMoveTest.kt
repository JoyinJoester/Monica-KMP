package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.*
import kotlinx.serialization.json.*

class NativeMdbxTokenMoveTest {
    private fun id() = UUID.randomUUID().toString()
    @Test fun encodedContentAndNestedEscapedReferencesOrFutureWalletRefuseMoveWithoutChangingSource() = runBlocking {
        val path=Files.createTempDirectory("mdbx-portable-reference-").resolve("tokens.mdbx")
        val session=NativeMdbxSession(path,"reference-synthetic");val source=id();val target=id();val token=id();val block=id()
        try {
            val raw="""{"version":1,"id":"$block","kind":"API_KEY","title":"key","data":{"key":"synthetic","notes":"${source.replace("-","\\u002d")}"}}"""
            val bytes=raw.encodeToByteArray()
            val encoded=java.util.Base64.getEncoder().encodeToString(bytes)
            val digest=java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val fields=buildJsonObject {
                put("schema","monica.api-token.fields.v1")
                put("custom_fields",buildJsonArray {
                    add(buildJsonObject { put("title","monica.content.block.$block");put("value",buildJsonObject { put("version",1);put("encoding","base64");put("parts",1);put("sha256",digest) }.toString());put("protected",true) })
                    add(buildJsonObject { put("title","monica.content.block.$block.0000");put("value",encoded);put("protected",true) })
                })
            }.toString()
            val empty=session.create("synthetic-master")
            val seeded=session.write(empty,listOf(MdbxWriteCommand.CreateProject(source,"Source"),MdbxWriteCommand.CreateProject(target,"Target"),
                MdbxWriteCommand.CreateEntry(token,source,"api-token","work","{}")) + NativeMdbxTokenMetadataStore.commands(token,source,null,fields,false))
            val selected=session.apiTokens(source,seeded.revision).items.map { it.item }
            assertEquals(NativeMdbxFailure.UNSUPPORTED,assertFailsWith<NativeMdbxException> { session.moveApiTokens(seeded.revision,selected,target) }.reason)
            assertEquals(Json.parseToJsonElement(fields),Json.parseToJsonElement(session.apiTokenMetadata(token,seeded.revision).payload!!))
            val previous=session.apiTokenMetadata(token,seeded.revision)
            val future="""{"schema":"monica.api-token.fields.v1","custom_fields":[{"title":"monica.content.wallet.note","value":"{\"version\":99}","protected":true}]}"""
            val changed=session.write(seeded.revision,NativeMdbxTokenMetadataStore.commands(token,source,previous,future,false))
            assertEquals(NativeMdbxFailure.UNSUPPORTED,assertFailsWith<NativeMdbxException> { session.moveApiTokens(changed.revision,session.apiTokens(source,changed.revision).items.map { it.item },target) }.reason)
            assertEquals(source,session.reveal(token,changed.revision).item.collectionId)
            val retained=Json.parseToJsonElement(session.apiTokenMetadata(token,changed.revision).payload!!).jsonObject
            assertEquals(Json.parseToJsonElement(future),retained)
            assertEquals("{\"version\":99}",retained.getValue("custom_fields").jsonArray.single().jsonObject.getValue("value").jsonPrimitive.content)
        } finally { session.close() }
    }
    @Test fun sameVaultMoveRetainsEntryFieldsFavoritesBytesAndIndependentRecovery() = runBlocking {
        val root = Files.createTempDirectory("mdbx-token-move-"); val path = root.resolve("tokens.mdbx")
        val session = NativeMdbxSession(path, "move-synthetic"); val source = id(); val target = id(); val token = id(); val asset = id()
        val fields = "{\"custom_fields\":[{\"protected\":true,\"title\":\"Scope\",\"value\":\"synthetic-secret\"}],\"notes\":\"retain\",\"schema\":\"monica.api-token.fields.v1\"}"
        val payload = "{\"schema\":\"monica.gateway.credential.v1\",\"token\":\"synthetic-token\",\"vendor\":[1,1,2]}"
        try {
            val empty = session.create("synthetic-master")
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(source, "Source"), MdbxWriteCommand.CreateProject(target, "Target"),
                MdbxWriteCommand.CreateEntry(token, source, "api-token", "work", payload)) + NativeMdbxTokenMetadataStore.commands(token, source, null, fields, true),
                listOf(MdbxAttachmentBatchCommand.Create(asset, source, token, "scope.txt", "text/plain", byteArrayOf(1,2,3,4))))
            val moved = session.moveApiTokens(seeded.revision, session.apiTokens(source, seeded.revision).items.map { it.item }, target)
            assertTrue(session.apiTokens(source, moved.revision).items.isEmpty())
            val row = session.apiTokens(target, moved.revision).items.single()
            assertEquals(token, row.item.id); assertTrue(row.favorite)
            val detail = session.reveal(token, moved.revision)
            assertEquals(payload, detail.payload); assertEquals(fields, session.apiTokenMetadata(token, moved.revision).payload)
            assertEquals(target, detail.attachments.single().collectionId); assertNotEquals(asset, detail.attachments.single().id)
            assertContentEquals(byteArrayOf(1,2,3,4), session.attachment(moved.revision, detail.attachments.single()))
            val recovery = NativeMdbxSession(Path.of(moved.recoveryPath), "recovery")
            try {
                val revision = recovery.open("synthetic-master")
                assertEquals(token, recovery.apiTokens(source, revision).items.single().item.id)
                assertTrue(recovery.apiTokens(target, revision).items.isEmpty())
                val old = recovery.reveal(token, revision)
                assertEquals(asset, old.attachments.single().id)
                assertContentEquals(byteArrayOf(1,2,3,4), recovery.attachment(revision, old.attachments.single()))
            } finally { recovery.close() }
            session.lock(); val cold = session.open("synthetic-master")
            assertEquals(target, session.reveal(token, cold).item.collectionId)
        } finally { session.close() }
    }

    @Test fun unknownLabelsAndEscapedAttachmentReferencesRefuseWithoutPartialMoves() = runBlocking {
        val path = Files.createTempDirectory("mdbx-token-move-refuse-").resolve("tokens.mdbx")
        val session = NativeMdbxSession(path, "move-synthetic"); val source = id(); val target = id(); val tokens = listOf(id(),id()); val asset = id()
        try {
            val empty = session.create("synthetic-master")
            val seeded = session.write(empty, listOf(MdbxWriteCommand.CreateProject(source,"Source"),MdbxWriteCommand.CreateProject(target,"Target")) +
                tokens.map { MdbxWriteCommand.CreateEntry(it,source,"api-token","work","{}") },
                listOf(MdbxAttachmentBatchCommand.Create(asset,source,tokens.last(),"scope.txt",null,byteArrayOf(1))))
            val label = id()
            val unknown = session.write(seeded.revision,listOf(MdbxWriteCommand.CreateObjectLabel(label,source,"com.future.label","{}",1u),
                MdbxWriteCommand.AssignObjectLabel(id(),tokens.last(),label)))
            assertEquals(NativeMdbxFailure.UNSUPPORTED,assertFailsWith<NativeMdbxException> {
                session.moveApiTokens(unknown.revision,session.apiTokens(source,unknown.revision).items.map { it.item },target)
            }.reason)
            assertEquals(2,session.apiTokens(source,unknown.revision).items.size)
            assertTrue(session.apiTokens(target,unknown.revision).items.isEmpty())
            val escaped = asset.replace("-","\\u002d")
            val referenced = session.write(unknown.revision,listOf(MdbxWriteCommand.UpdateEntry(tokens.first(),source,"api-token","work","{\"future\":\"$escaped\"}")))
            // Reference the first entry's own attachment, so it cannot be replaced under unknown semantics.
            val firstAsset = session.write(referenced.revision, listOf(MdbxWriteCommand.UpdateEntry(tokens.first(),source,"api-token","work","{\"future\":\"$escaped\"}")),
                listOf(MdbxAttachmentBatchCommand.Create(asset.replaceRange(0,1,if(asset.startsWith("a")) "b" else "a"),source,tokens.first(),"other.txt",null,byteArrayOf(2))))
            val own = session.reveal(tokens.first(),firstAsset.revision).attachments.single().id.replace("-","\\u002d")
            val final = session.write(firstAsset.revision,listOf(MdbxWriteCommand.UpdateEntry(tokens.first(),source,"api-token","work","{\"future\":\"$own\"}")))
            assertEquals(NativeMdbxFailure.UNSUPPORTED,assertFailsWith<NativeMdbxException> {
                session.moveApiTokens(final.revision,session.apiTokenSummaries(final.revision,listOf(tokens.first())).map { it.item },target)
            }.reason)
            assertEquals(2,session.apiTokens(source,final.revision).items.size)
        } finally { session.close() }
    }

    @Test fun nativeRelationsAreRetainedOnRefusalAndCompositeMoveRollsBackAfterAssetFailure() = runBlocking {
        val path = Files.createTempDirectory("mdbx-token-move-rollback-").resolve("tokens.mdbx")
        val session = NativeMdbxSession(path,"move-synthetic"); val source=id(); val target=id(); val token=id(); val peer=id(); val asset=id()
        try {
            val empty=session.create("synthetic-master")
            val seeded=session.write(empty,listOf(MdbxWriteCommand.CreateProject(source,"Source"),MdbxWriteCommand.CreateProject(target,"Target"),
                MdbxWriteCommand.CreateEntry(token,source,"api-token","work","{}"),MdbxWriteCommand.CreateEntry(peer,source,"note","peer","{}")),
                listOf(MdbxAttachmentBatchCommand.Create(asset,source,token,"scope.txt",null,byteArrayOf(4,5,6))))
            val baseline=session.apiTokens(source,seeded.revision).items.single().item
            openVault(path.toString(),"synthetic-master","raw-test").use { vault ->
                val branches=vault.listBranches()
                assertFails { vault.executePcGuardedCompositeWrite(vault.info().vaultId,branches,id(),
                    listOf(MdbxWriteCommand.MoveEntry(token,source,target)),
                    listOf(MdbxAttachmentBatchCommand.Create(id(),target,token,"scope.txt",null,byteArrayOf(4,5,6)),
                        MdbxAttachmentBatchCommand.Delete(asset),MdbxAttachmentBatchCommand.Delete(id()))) }
                assertEquals(source,vault.getObjectSummary(token)?.collectionId)
                assertEquals(branches.map { it.headCommitId },vault.listBranches().map { it.headCommitId })
                assertFalse(vault.getAttachment(asset)!!.deleted)
                vault.createObjectRelation(token,peer,"com.monica.mail.reply-to","{\"position\":1}",1u)
            }
            val observed=session.collections().revision
            assertEquals(NativeMdbxFailure.UNSUPPORTED,assertFailsWith<NativeMdbxException> {
                session.moveApiTokens(observed,listOf(baseline),target)
            }.reason)
            assertEquals(source,session.reveal(token,observed).item.collectionId)
            assertContentEquals(byteArrayOf(4,5,6),session.attachment(observed,session.reveal(token,observed).attachments.single()))
        } finally { session.close() }
    }
}
