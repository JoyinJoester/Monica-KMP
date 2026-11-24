package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import takagi.ru.monica.utils.AndroidArchiveReference
import takagi.ru.monica.utils.PortableBackupCrypto
import takagi.ru.monica.data.BackupEncryptionFormat
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.*
import kotlin.test.*

class AndroidArchiveCompatibilityTest {
    @Test fun currentFolderLayoutImportsRelationshipsFieldsHistoryTrashAndEmptyFolders() {
        val files = linkedMapOf<String, ByteArray>()
        fun add(path: String, text: String) { files[path] = text.encodeToByteArray() }
        add("folders/工作/passwords/password_5.json", """{"id":5,"title":"项目","username":" user ","password":" p;:\"\n ","categoryName":"工作","createdAt":10,"updatedAt":20,"boundNoteId":7,"ssoRefEntryId":6,"passwordGroupId":"group:abc","unknownFuture":{"keep":"yes"},"customFields":[{"title":"重复","value":"first","isProtected":true},{"title":"重复","value":"second","isProtected":false}]}""")
        add("folders/工作/passwords/password_6.json", """{"id":6,"title":"SSO target","username":"u","password":"p","createdAt":10,"updatedAt":20}""")
        add("folders/工作/notes/note_7.json", """{"id":7,"title":"note","itemData":"{\"content\":\"原始正文\",\"unknownNote\":true}","categoryName":"工作","createdAt":10,"updatedAt":20,"isArchived":true,"archivedAt":19}""")
        add("folders/工作/authenticators/totp_8.json", """{"id":8,"title":"OTP","itemData":"{\"secret\":\"JBSWY3DPEHPK3PXP\",\"boundPasswordId\":5,\"otpType\":\"HOTP\",\"counter\":42}","createdAt":10,"updatedAt":20}""")
        add("password_history.json", """[{"entryId":5,"password":" prior ","lastUsedAt":11}]""")
        add("categories.json", """[{"id":1,"name":"工作","sortOrder":3},{"id":2,"name":"空文件夹","sortOrder":4}]""")
        add("trash/trash_passwords.json", """[{"id":9,"title":"trash","username":"u","password":"old","deletedAt":50,"createdAt":10,"updatedAt":20}]""")
        val decoded = decoder().decodeOriginalAndroidBackup(zip(files), "", 100).data
        val entry = decoded.entries.single { it.legacyAndroidId == 5L }
        assertEquals(" user ", entry.username)
        assertEquals("android-secure:7", entry.boundNoteId)
        assertEquals("android-password:6", entry.ssoRefEntryId)
        assertEquals("group:abc", entry.passwordGroupId)
        assertEquals(listOf("first", "second"), entry.customFields.map { it.value })
        assertEquals(listOf(true,false), entry.customFields.map { it.isProtected })
        assertEquals(" prior ", entry.passwordHistory.single().password)
        assertEquals("android-password:5", decoded.secureItems.single { it.authenticator != null }.authenticator!!.boundPasswordId)
        assertTrue(decoded.entries.single { it.legacyAndroidId == 9L }.isDeleted)
        assertTrue(decoded.categories.any { it.name == "空文件夹" })
        val reexport = unzip(encodeAndroidArchive(decoded))
        val record = Json.parseToJsonElement(reexport.getValue("passwords/password_5.json").decodeToString()).jsonObject
        assertEquals(7L, record.getValue("boundNoteId").jsonPrimitive.long)
        assertEquals(6L, record.getValue("ssoRefEntryId").jsonPrimitive.long)
        assertEquals("yes", record["unknownFuture"]!!.jsonObject["keep"]!!.jsonPrimitive.content)
        assertEquals(entry.password, AndroidArchiveReference.validate("PASSWORD", record)["password"]!!.jsonPrimitive.content)
        val note = Json.parseToJsonElement(reexport.getValue("notes/item_7.json").decodeToString()).jsonObject
        assertTrue(Json.parseToJsonElement(note["itemData"]!!.jsonPrimitive.content).jsonObject["unknownNote"]!!.jsonPrimitive.boolean)
        assertTrue(AndroidArchiveReference.validate("NOTE", note)["isArchived"]!!.jsonPrimitive.boolean)
    }

    @Test fun kmpExportsAllSixLocalTypesReadableByOriginalAndroidModelsAndBothCryptoProfiles() {
        val items = listOf(
            VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData(" a\n;b ", listOf("tag"))),
            VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP", authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", otpType = VaultOtpType.HOTP, counter = 42, boundPasswordId = "login")),
            VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("4111111111111111", "A", "12", "2030", "123")),
            VaultSecureItem("doc", VaultSecureItemType.DOCUMENT, "Document", document = VaultDocumentData(VaultDocumentType.PASSPORT, "X123", "A")),
            VaultSecureItem("address", VaultSecureItemType.BILLING_ADDRESS, "Address", billingAddress = VaultBillingAddressData(streetAddress = "测试街道")),
            VaultSecureItem("payment", VaultSecureItemType.PAYMENT_ACCOUNT, "Payment", paymentAccount = VaultPaymentAccountData(provider = "Synthetic", accountId = "123")),
        ).map { it.copy(createdAtEpochMillis = 10, updatedAtEpochMillis = 20) }
        val data = PortableVaultData(exportedAtEpochMillis = 100, entries = listOf(VaultEntry("login", "Login", "u", " p \n", boundNoteId = "note", createdAtEpochMillis = 10, updatedAtEpochMillis = 20)), secureItems = items)
        val plain = encodeAndroidArchive(data)
        for ((path, bytes) in unzip(plain).filterKeys { isAndroidRecordPath(it) }) {
            val raw = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            val type = if (path.startsWith("passwords/")) "PASSWORD" else raw["itemType"]!!.jsonPrimitive.content
            assertEquals(raw["title"], AndroidArchiveReference.validate(type, raw)["title"])
            if (type != "PASSWORD") {
                val reference = AndroidArchiveReference.validatePayload(type, raw["itemData"]!!.jsonPrimitive.content)
                if (type == "TOTP") { assertEquals(42L, reference["counter"]!!.jsonPrimitive.long); assertEquals(1L, reference["boundPasswordId"]!!.jsonPrimitive.long) }
            }
        }
        for (format in AndroidBackupFormat.entries) {
            val kmp = AndroidBackupEncryption.encrypt(plain, MASTER, format)
            assertContentEquals(plain, PortableBackupCrypto.decrypt(kmp, MASTER))
            val original = PortableBackupCrypto.encrypt(plain, MASTER,
                if (format == AndroidBackupFormat.ENHANCED_V2) BackupEncryptionFormat.ENHANCED_V2 else BackupEncryptionFormat.COMPATIBLE_V1)
            val decoded = decoder().decodeOriginalAndroidBackup(original, MASTER, 100).data
            assertEquals(6, decoded.secureItems.size)
            assertEquals(" p \n", decoded.entries.single().password)
            assertEquals(42, decoded.secureItems.single { it.authenticator != null }.authenticator!!.counter)
            assertEquals("测试街道", decoded.secureItems.single { it.billingAddress != null }.billingAddress!!.streetAddress)
        }
    }

    @Test fun duplicateIdsMissingLinksUnsafeNamesAndDamagedAttachmentsAreRejected() {
        fun password(id: Int, link: Int? = null) = """{"id":$id,"title":"S","username":"u","password":"p","ssoRefEntryId":${link ?: "null"}}""".encodeToByteArray()
        assertFails { decoder().decodeOriginalAndroidBackup(zip(mapOf("passwords/a.json" to password(1), "passwords/b.json" to password(1))), "", 100) }
        assertFails { decoder().decodeOriginalAndroidBackup(zip(mapOf("passwords/a.json" to password(1, 99))), "", 100) }
        assertFails { decoder().decodeOriginalAndroidBackup(zip(mapOf("../passwords/a.json" to password(1))), "", 100) }
        val original = attachmentData()
        val plain = encodeAndroidArchive(original)
        assertFails { decoder().decodeOriginalAndroidBackup(plain, "", 100) }
        val files = unzip(plain).toMutableMap()
        files["attachments_portable/attachment_0.bin"] = byteArrayOf(9,9,9)
        val envelope = AndroidBackupEncryption.encrypt(zip(files), MASTER, AndroidBackupFormat.ENHANCED_V2)
        assertFails { decoder().decodeOriginalAndroidBackup(envelope, MASTER, 100) }
    }

    @Test fun encryptedUnknownAssetsAndCollidingLegacyIdsSurviveWithoutActivatingPlatformState() {
        val extras = mapOf("keepass/test.kdbx" to Base64.getEncoder().encodeToString(byteArrayOf(1,2,3)))
        val data = PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(
            VaultEntry("a", "A", "a", "a", legacyAndroidId = 1), VaultEntry("b", "B", "b", "b", legacyAndroidId = 1, ssoRefEntryId = "a")), androidBackupExtras = extras)
        val plain = encodeAndroidArchive(data)
        val original = PortableBackupCrypto.encrypt(plain, MASTER, BackupEncryptionFormat.ENHANCED_V2)
        val decoded = decoder().decodeOriginalAndroidBackup(original, MASTER, 10)
        assertEquals(extras, decoded.data.androidBackupExtras)
        assertEquals(2, decoded.data.entries.map { it.legacyAndroidId }.distinct().size)
        assertTrue(decoded.data.entries.all { it.keepassDatabaseId == null })
        assertEquals("RETAINED_ASSET", decoded.preview.skippedItems.single().itemType)
    }

    @Test fun attachmentImportUsesFreshKeysAndAtomicSnapshotWithFailureAndColdRead() = runTest {
        for (failure in listOf("none", "before", "after")) {
            val storage = Storage()
            val blobs = Blobs()
            val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
            try {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                val original = storage.bytes!!.copyOf()
                storage.failure = failure
                val source = PortableBackupCrypto.encrypt(encodeAndroidArchive(attachmentData()), MASTER, BackupEncryptionFormat.ENHANCED_V2)
                val incoming = decoder().decodeOriginalAndroidBackup(source, MASTER, 10).data
                if (failure == "none") service.importPortableData(incoming, PortableImportMode.MERGE, 10)
                else assertFails { service.importPortableData(incoming, PortableImportMode.MERGE, 10) }
                if (failure == "before") {
                    assertContentEquals(original, storage.bytes)
                    assertTrue(blobs.values.isEmpty())
                } else {
                    val saved = service.getAll().single().attachments.single()
                    assertNotEquals("attachment", saved.id)
                    assertFalse(blobs.values.getValue(saved.id).contentEquals(byteArrayOf(1,2,3)))
                    assertContentEquals(byteArrayOf(1,2,3), service.readAttachmentContent(saved.id))
                    storage.failure = "none"
                    service.lock()
                    assertIs<VaultOpenResult.Success>(service.unlock(MASTER))
                    assertContentEquals(byteArrayOf(1,2,3), service.readAttachmentContent(saved.id))
                    val exported = service.exportPortableData(10)
                    assertEquals(Base64.getEncoder().encodeToString(byteArrayOf(1,2,3)), exported.attachmentPayloads[saved.id])
                }
            } finally { service.close() }
        }
    }

    @Test fun lockDuringAttachmentWriteLeavesNoNewSnapshotOrOwnedBlob() = runTest {
        val storage = Storage(); val blobs = Blobs()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            val original = storage.bytes!!.copyOf()
            blobs.afterWrite = service::invalidateSessionAccess
            assertFails { service.importPortableData(attachmentData(), PortableImportMode.MERGE, 10) }
            assertContentEquals(original, storage.bytes)
            assertTrue(blobs.values.isEmpty())
        } finally { service.close() }
    }

    @Test fun ambiguousAndroidMergeRejectsBeforeCreatingAnyAttachment() = runTest {
        val storage = Storage(); val blobs = Blobs()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            service.upsert(VaultEntry("login", "Existing", "original", "original"))
            val original = storage.bytes!!.copyOf()
            val incoming = attachmentData().let { data -> data.copy(entries = data.entries.map { it.copy(androidBackupMetadata = buildJsonObject { put("id", 1) }) }) }
            assertFails { service.importPortableData(incoming, PortableImportMode.MERGE, 10) }
            assertContentEquals(original, storage.bytes)
            assertTrue(blobs.values.isEmpty())
        } finally { service.close() }
    }

    @Test fun unobservableCommittedImportKeepsEncryptedBlobsForColdRecovery() = runTest {
        val storage = Storage(); val blobs = Blobs()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            storage.failure = "unknown"
            assertFails { service.importPortableData(attachmentData(), PortableImportMode.MERGE, 10) }
            assertFalse(service.isUnlocked)
            assertEquals(1, blobs.values.size)
            storage.failure = "none"; storage.observationFails = false
            assertIs<VaultOpenResult.Success>(service.unlock(MASTER))
            val id = service.getAll().single().attachments.single().id
            assertContentEquals(byteArrayOf(1,2,3), service.readAttachmentContent(id))
        } finally { service.close() }
    }

    @Test fun absentLocalAttachmentBytesRejectWithoutChangingTheVault() = runTest {
        val storage = Storage(); val blobs = Blobs()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            val original = storage.bytes!!.copyOf()
            assertFails { service.importPortableData(attachmentData().copy(attachmentPayloads = emptyMap()), PortableImportMode.MERGE, 10) }
            assertContentEquals(original, storage.bytes)
            assertTrue(blobs.values.isEmpty())
        } finally { service.close() }
    }

    @Test fun retainedPasskeyOwnerUsesOriginalRecordIdentityAfterRenumbering() {
        val raw = """{"credentialId":"synthetic","privateKeyAlias":"PKCS8|synthetic","boundPasswordId":1}"""
        val data = PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(
            VaultEntry("different", "Other", "other", "other", legacyAndroidId = 1),
            VaultEntry("original", "Original", "original", "original", legacyAndroidId = 1, androidBackupMetadata = buildJsonObject { put("id", 1) })),
            androidBackupExtras = mapOf("passkeys/key.json" to Base64.getEncoder().encodeToString(raw.encodeToByteArray())))
        val exported = unzip(encodeAndroidArchive(data))
        val key = Json.parseToJsonElement(exported.getValue("passkeys/key.json").decodeToString()).jsonObject
        assertEquals(2L, key["boundPasswordId"]!!.jsonPrimitive.long)
        assertEquals("PKCS8|synthetic", key["privateKeyAlias"]!!.jsonPrimitive.content)
        val orphaned = unzip(encodeAndroidArchive(data.copy(entries = data.entries.take(1))))
        assertEquals(JsonNull, Json.parseToJsonElement(orphaned.getValue("passkeys/key.json").decodeToString()).jsonObject["boundPasswordId"])
    }

    @Test fun incompleteNativeTokenManifestIsRejectedInsteadOfReportingAnEmptySuccessfulImport() {
        val files = mapOf("database_export.json" to """{"version":1,"source":"LOCAL","nativeTokenCount":1}""".encodeToByteArray())
        assertFails { decoder().decodeOriginalAndroidBackup(zip(files), "", 1) }
    }

    @Test fun assetOnlyOriginalBackupRetainsNestedPasskeysWithoutCreatingUsableHandles() {
        val path = "folders/未分类/passkeys/passkey_synthetic.json"
        val key = """{"credentialId":"synthetic","privateKeyAlias":"PKCS8|synthetic","boundPasswordId":null}""".encodeToByteArray()
        val files = mapOf(path to key, "keepass/synthetic.kdbx" to byteArrayOf(1, 2, 3))
        val original = PortableBackupCrypto.encrypt(zip(files), MASTER, BackupEncryptionFormat.ENHANCED_V2)
        val decoded = decoder().decodeOriginalAndroidBackup(original, MASTER, 1)
        assertTrue(decoded.data.entries.isEmpty())
        assertTrue(decoded.data.passkeys.isEmpty())
        assertEquals(files.keys, decoded.data.androidBackupExtras.keys)
        assertEquals(2, decoded.preview.skippedItems.size)
        assertTrue(decoded.preview.skippedItems.all { it.itemType == "RETAINED_ASSET" })
        val reexport = unzip(encodeAndroidArchive(decoded.data))
        assertContentEquals(key, reexport.getValue(path))
        assertContentEquals(files.getValue("keepass/synthetic.kdbx"), reexport.getValue("keepass/synthetic.kdbx"))
        assertFails { decoder().decodeOriginalAndroidBackup(zip(files), "", 1) }
    }

    @Test fun nestedPasskeyAssetsRequireEncryptionEvenBesideOrdinaryModernRecords() {
        val files = mapOf("passwords/a.json" to """{"id":1,"title":"S","username":"u","password":"p"}""".encodeToByteArray(),
            "folders/工作/passkeys/key.json" to """{"credentialId":"synthetic","privateKeyAlias":"PKCS8|synthetic"}""".encodeToByteArray())
        assertFails { decoder().decodeOriginalAndroidBackup(zip(files), "", 1) }
        val original = PortableBackupCrypto.encrypt(zip(files), MASTER, BackupEncryptionFormat.ENHANCED_V2)
        val decoded = decoder().decodeOriginalAndroidBackup(original, MASTER, 1).data
        assertEquals(1, decoded.entries.size)
        assertEquals(1, decoded.androidBackupExtras.size)
    }

    @Test fun legacyCsvWithCategoryMetadataAndAssetsKeepsRecordsAndEveryRetainedFile() {
        val csv = "ID,Type,Title,Data,Notes,Favorite,ImagePaths,CreatedAt,UpdatedAt,CategoryId,KeePassDatabaseId,KeePassGroupPath,BitwardenVaultId,BitwardenFolderId\n" +
            "1,PASSWORD,Legacy,username:u;password:p,,false,,1,2,,,,,\n"
        val files = mapOf("passwords.csv" to csv.encodeToByteArray(),
            "categories.json" to """[{"id":1,"name":"Empty","sortOrder":0}]""".encodeToByteArray(),
            "keepass/synthetic.kdbx" to byteArrayOf(4, 5, 6))
        val original = PortableBackupCrypto.encrypt(zip(files), MASTER, BackupEncryptionFormat.COMPATIBLE_V1)
        val decoded = decoder().decodeOriginalAndroidBackup(original, MASTER, 1)
        assertEquals("Legacy", decoded.data.entries.single().title)
        assertEquals("p", decoded.data.entries.single().password)
        assertEquals(files.keys - "passwords.csv", decoded.data.androidBackupExtras.keys)
        val reexport = unzip(encodeAndroidArchive(decoded.data))
        assertContentEquals(files.getValue("categories.json"), reexport.getValue("categories.json"))
        assertContentEquals(files.getValue("keepass/synthetic.kdbx"), reexport.getValue("keepass/synthetic.kdbx"))
        assertFails { decoder().decodeOriginalAndroidBackup(zip(files), "", 1) }
        val incomplete = files + ("database_export.json" to """{"version":1,"nativeTokenCount":1}""".encodeToByteArray())
        assertFails { decoder().decodeOriginalAndroidBackup(PortableBackupCrypto.encrypt(zip(incomplete), MASTER, BackupEncryptionFormat.ENHANCED_V2), MASTER, 1) }
    }

    private fun attachmentData() = PortableVaultData(exportedAtEpochMillis = 1,
        entries = listOf(VaultEntry("login", "S", "u", "p", attachments = listOf(VaultAttachment("attachment", VaultAttachment.SOURCE_LOCAL, "文档.bin", sizeBytes = 3, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)))),
        attachmentPayloads = mapOf("attachment" to Base64.getEncoder().encodeToString(byteArrayOf(1,2,3))))
    private fun decoder() = MonicaAndroidMigrationCodec(JvmVaultCrypto())
    private fun zip(files: Map<String, ByteArray>) = ByteArrayOutputStream().also { output -> ZipOutputStream(output).use { stream ->
        for ((name, bytes) in files) { stream.putNextEntry(ZipEntry(name)); stream.write(bytes); stream.closeEntry() }
    } }.toByteArray()
    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = linkedMapOf<String, ByteArray>().also { files ->
        ZipInputStream(ByteArrayInputStream(bytes)).use { stream ->
            var entry = stream.nextEntry
            while (entry != null) { if (!entry.isDirectory) files[entry.name] = stream.readBytes(); stream.closeEntry(); entry = stream.nextEntry }
        }
    }
    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        var failure = "none"
        var observationFails = false
        override suspend fun exists() = bytes != null
        override suspend fun read(): ByteArray? { if (observationFails) error("synthetic observation failure"); return bytes?.copyOf() }
        override suspend fun write(data: ByteArray) { if (failure == "before") error("synthetic precommit"); bytes = data.copyOf(); if (failure == "unknown") { observationFails = true; error("synthetic unknown postcommit") }; if (failure == "after") error("synthetic postcommit") }
    }
    private class Blobs : AttachmentBlobStorage {
        val values = linkedMapOf<String, ByteArray>()
        var afterWrite: () -> Unit = {}
        override suspend fun write(attachmentId: String, data: ByteArray): String { values[attachmentId] = data.copyOf(); afterWrite(); return "synthetic:$attachmentId" }
        override suspend fun read(attachmentId: String) = values[attachmentId]?.copyOf()
        override suspend fun delete(attachmentId: String) { values.remove(attachmentId)?.fill(0) }
    }
    private companion object { const val MASTER = "Synthetic-中文-é-🔒!" }
}
