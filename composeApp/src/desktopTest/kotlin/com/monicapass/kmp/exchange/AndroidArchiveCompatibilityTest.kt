package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import takagi.ru.monica.utils.AndroidArchiveReference
import takagi.ru.monica.utils.PortableBackupCrypto
import takagi.ru.monica.data.BackupEncryptionFormat
import takagi.ru.monica.data.model.CardFaceConfig
import takagi.ru.monica.data.model.validatedOrNull
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.*
import kotlin.test.*

class AndroidArchiveCompatibilityTest {
    @Test fun changingOnlyThePasswordPreservesTheImportedLoginName() {
        val files = mutableMapOf<String, ByteArray>()
        val username = "  user:with;delimiters,\"quoted\"  "
        files["passwords/login.json"] = buildJsonObject {
            put("id", 1); put("title", "Example"); put("username", username); put("password", "before")
        }.toString().encodeToByteArray()
        val data = decodeEncrypted(files).data
        val login = data.entries.single()
        val edited = PasswordEntryDraft.fromEntry(login).copy(password = "after").toEntry(login, 20) { error("Unexpected insert") }
        val restored = decodeEncrypted(exportEncrypted(data.copy(entries = listOf(edited)))).data.entries.single()
        assertEquals(username, restored.username)
        assertEquals("after", restored.password)
    }

    @Test fun legacyNotePayloadsSurviveEncryptedImportAndReexport() {
        val files = filesWithLogin()
        val legacy = listOf("  纯文本\n第二行  ", JsonPrimitive("引号内的正文").toString(), "", "{}", null)
        legacy.forEachIndexed { index, data ->
            files["notes/item_$index.json"] = buildJsonObject {
                put("id", index + 1)
                put("title", "Legacy $index")
                if (data != null) put("itemData", data)
                if (index == 0) put("imagePaths", "cover.jpg")
                put("notes", "备用正文")
            }.toString().encodeToByteArray()
        }
        val imported = decodeEncrypted(files).data
        val restored = decodeEncrypted(exportEncrypted(imported)).data
        for (data in listOf(imported, restored)) {
            assertEquals(
                listOf(legacy.first(), "引号内的正文", "备用正文", "备用正文", "备用正文"),
                data.secureItems.sortedBy { it.legacyAndroidId }.map { it.note?.content },
            )
            assertEquals(listOf("cover.jpg"), data.secureItems.single { it.legacyAndroidId == 1L }.imageReferences)
        }
    }

    @Test fun legacyTextWithJsonPrefixesRoundTripsWithoutRelaxingStructuredNoteValidation() {
        val files = filesWithLogin()
        fun putNote(id: Int, text: String) {
            files["notes/item_$id.json"] = buildJsonObject {
                put("id", id)
                put("title", "Legacy $id")
                put("itemData", text)
            }.toString().encodeToByteArray()
        }
        val bodies = listOf("{unfinished outline", "\"first line\nsecond line", "  {project} notes  ")
        bodies.forEachIndexed { index, text -> putNote(index + 1, text) }
        val restored = decodeEncrypted(exportEncrypted(decodeEncrypted(files).data)).data
        assertEquals(bodies, restored.secureItems.sortedBy { it.legacyAndroidId }.map { it.note?.content })

        putNote(4, """{"content":"MDK|device-only"}""")
        assertFailsWith<IllegalArgumentException> { decodeAndroidArchiveFiles(files, 20, authenticated = true) }
        putNote(4, """{"content":"valid","tags":false}""")
        assertFailsWith<IllegalArgumentException> { decodeAndroidArchiveFiles(files, 20, authenticated = true) }
    }

    @Test fun androidNoteMirrorsFollowEditsAndClearsWhileIndependentAnnotationsSurvive() = runTest {
        val files = filesWithLogin()
        fun note(id: Int, body: String, notes: String) {
            files["notes/item_$id.json"] = buildJsonObject {
                put("id", id)
                put("title", "Note $id")
                put("notes", notes)
                put("itemData", buildJsonObject { put("content", body); put("future", true) }.toString())
            }.toString().encodeToByteArray()
        }
        note(1, "原正文", "原正文")
        note(2, "", "旧版正文")
        note(3, "独立正文", "独立备注")
        val data = decodeEncrypted(files).data
        val service = SecureVaultService(Storage(), JvmVaultCrypto(10_000), Blobs())
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            service.importPortableData(data, PortableImportMode.MERGE, 10)
            val items = service.getSecureItems().sortedBy { it.legacyAndroidId }
            assertEquals("旧版正文", items[1].note?.content)
            for (item in items) {
                val edited = if (item == items.first()) "" else "新正文"
                service.saveSecureItem(item.copy(note = item.note!!.copy(content = edited)), 20)
            }
            service.lock()
            assertIs<VaultOpenResult.Success>(service.unlock(MASTER))
            val saved = service.exportPortableData(30)
            assertEquals(listOf("", "新正文", "独立备注"), saved.secureItems.sortedBy { it.legacyAndroidId }.map { it.notes })
            // Simulate a vault saved by an earlier desktop version with a stale mirror.
            val exported = exportEncrypted(saved.copy(secureItems = saved.secureItems.map {
                if (it.legacyAndroidId == 1L) it.copy(notes = "原正文") else it
            }))
            val restored = decodeEncrypted(exported).data.secureItems.sortedBy { it.legacyAndroidId }
            assertEquals(listOf("", "新正文", "独立备注"), restored.map { it.notes })
            assertEquals(listOf("", "新正文", "新正文"), restored.map { it.note?.content })
            assertEquals(JsonPrimitive(true), exported.itemPayload("notes/item_1.json")["future"])
        } finally {
            service.close()
        }
    }

    @Test fun encryptedAndroidFacesRoundTripAllLayoutsAndDisplayModesForEveryWalletType() {
        val layouts = mapOf(
            "Brand" to VaultCardFaceLayout.BRAND, "Bank" to VaultCardFaceLayout.CLASSIC,
            "Ticket" to VaultCardFaceLayout.TICKET, "Poster" to VaultCardFaceLayout.POSTER,
            "Badge" to VaultCardFaceLayout.BADGE, "Rail" to VaultCardFaceLayout.RAIL,
        )
        val walletTypes = mapOf(
            "bank_cards" to """{"cardNumber":"1111","cardholderName":"A","expiryMonth":"12","expiryYear":"2030"}""",
            "documents" to """{"documentType":"PASSPORT","documentNumber":"X1","fullName":"A"}""",
            "billing_addresses" to """{"fullName":"A","streetAddress":"Demo"}""",
        )
        val files = linkedMapOf<String, ByteArray>()
        val expected = mutableMapOf<Int, Pair<String, JsonObject>>()
        for ((directory, base) in walletTypes) {
            for ((index, layout) in layouts.keys.withIndex()) {
                val id = expected.size + 1
                val face = buildJsonObject {
                    put("layout", layout)
                    put("displayMode", listOf("ALL", "CARD_NUMBER_ONLY", "HIDDEN")[index % 3])
                    put("imageAttachmentName", JsonNull)
                    put("autoMatch", false)
                    put("showBrandIcon", false)
                    put("hideSubtitle", true)
                    put("hideFooterStart", true)
                    put("hideFooterEnd", true)
                    put("brightness", 123)
                    put("blur", 15)
                    put("weight", 740)
                    put("width", 88)
                }
                expected[id] = directory to face
                val payload = JsonObject(Json.parseToJsonElement(base).jsonObject + ("cardFace" to face))
                files["folders/demo/$directory/item_$id.json"] = secureRecord(id, payload)
            }
        }
        val result = decodeEncrypted(files)
        assertTrue(result.preview.skippedItems.isEmpty())
        assertEquals(expected.size, result.data.secureItems.size)
        val exported = exportEncrypted(result.data)
        for (item in result.data.secureItems) {
            val id = item.legacyAndroidId!!.toInt()
            val (directory, original) = expected.getValue(id)
            val face = assertNotNull(item.bankCard?.cardFace ?: item.document?.cardFace ?: item.billingAddress?.cardFace)
            assertEquals(layouts.getValue(original.getValue("layout").jsonPrimitive.content), face.layout)
            assertEquals(original.getValue("displayMode").jsonPrimitive.content, face.displayMode.name)
            assertEquals(740, face.fontWeight)
            assertEquals(88, face.fontWidth)
            assertFalse(face.autoMatch)
            assertEquals("", face.imageAttachmentName)
            val payload = exported.itemPayload("$directory/item_$id.json")
            val android = AndroidArchiveReference.validatePayload(item.itemType.name, payload.toString())
            assertEquals(original, android.getValue("cardFace"))
            assertFalse("fontWeight" in payload.getValue("cardFace").jsonObject)
            assertFalse("fontWidth" in payload.getValue("cardFace").jsonObject)
        }
    }

    @Test fun absentEmptyLegacyAndFutureCardFacesRemainDistinctInMixedEncryptedArchive() {
        val faces = listOf(
            null, "null", "{}", """{"imageAttachmentName":null}""", """{"imageAttachmentName":""}""",
            """{"imageAttachmentName":"cover.jpg"}""",
            """{"imageAttachmentName":"cover.jpg","weight":740,"width":88}""",
            """{"imageAttachmentName":"","layout":"POSTER","fontWeight":690,"fontWidth":92,"template":"Cafe"}""",
            """{"imageAttachmentName":"old.jpg","cropScale":1.5}""",
            """{"layout":"FutureLayout","future":{"a":1}}""", """{"displayMode":"FUTURE"}""",
            """{"layout":"Badge","weight":1000,"width":40,"brightness":180,"blur":-1}""",
            """{"imageAttachmentName":"../cover.jpg"}""",
        )
        val files = filesWithLogin()
        faces.forEachIndexed { index, text ->
            val payload = buildJsonObject {
                put("fullName", "A")
                if (text != null) put("cardFace", Json.parseToJsonElement(text))
            }
            files["folders/demo/billing_addresses/item_$index.json"] = secureRecord(index + 1, payload)
        }
        val result = decodeEncrypted(files)
        assertEquals(1, result.data.entries.size)
        assertEquals(faces.size, result.preview.secureItemCount)
        assertEquals(listOf(10L, 11L, 13L), result.preview.skippedItems.map { it.legacyId })
        assertTrue(result.preview.skippedItems.all { it.itemType == "CARD_FACE" && "fixture" !in it.title })
        val imported = result.data.secureItems.map { it.billingAddress!!.cardFace }
        assertNull(imported[0])
        assertNull(imported[1])
        for (index in 2..4) {
            assertEquals(VaultCardFaceConfig("", layout = VaultCardFaceLayout.BRAND, fontWeight = 550), imported[index])
        }
        assertEquals(VaultCardFaceConfig("cover.jpg", fontWeight = 550), imported[5])
        assertEquals(VaultCardFaceConfig("cover.jpg", fontWeight = 740, fontWidth = 88), imported[6])
        assertEquals(VaultCardFaceConfig("", layout = VaultCardFaceLayout.POSTER, fontWeight = 690, fontWidth = 92, template = "Cafe"), imported[7])
        assertEquals(VaultCardFaceConfig("old.jpg", cropScale = 1.5f), imported[8])
        assertEquals(VaultCardFaceDisplayMode.HIDDEN, imported[9]?.displayMode)
        assertEquals(VaultCardFaceDisplayMode.HIDDEN, imported[10]?.displayMode)
        assertEquals(VaultCardFaceConfig("", layout = VaultCardFaceLayout.BADGE, fontWeight = 900, fontWidth = 50, brightness = 150), imported[11])
        assertEquals(VaultCardFaceDisplayMode.HIDDEN, imported[12]?.displayMode)
        assertEquals("", imported[12]?.imageAttachmentName)
        val exported = exportEncrypted(result.data.copy(secureItems = result.data.secureItems.map { item ->
            if (item.legacyAndroidId != 6L) item else item.copy(billingAddress = item.billingAddress!!.copy(cardFace = null))
        }))
        fun face(id: Int) = exported.itemPayload("billing_addresses/item_$id.json").getValue("cardFace")
        assertEquals(JsonNull, face(6))
        assertEquals(JsonNull, face(5).jsonObject["imageAttachmentName"])
        assertEquals(JsonPrimitive("Poster"), face(8).jsonObject["layout"])
        assertEquals(JsonPrimitive("Cafe"), face(8).jsonObject["template"])
        for (index in listOf(9, 10, 12)) assertEquals(Json.parseToJsonElement(faces[index]!!), face(index + 1))
        val edited = result.data.secureItems.first().copy(billingAddress = VaultBillingAddressData(cardFace = VaultCardFaceConfig("dir/cover.jpg")))
        assertFailsWith<IllegalArgumentException> { encodeAndroidArchive(result.data.copy(secureItems = listOf(edited))) }
    }

    @Test fun encryptedCardEditAndColdReopenPreserveUnknownFieldsAndResolveTheOwnedAttachmentByName() = runTest {
        val files = filesWithLogin()
        val payload = Json.parseToJsonElement("""{
            "cardNumber":"1111","cardholderName":"A","expiryMonth":"12","expiryYear":"2030","futureCard":true,
            "cardFace":{"imageAttachmentName":"cover.jpg","layout":"Poster","futureFace":{"a":[1,2]},
                "crop":{"left":1.0,"top":2.0,"width":10.0,"height":6.0,"futureCrop":42}}
        }""").jsonObject
        files["folders/demo/bank_cards/bank_card_2.json"] = secureRecord(2, payload, """["cover.jpg"]""")
        files["attachments_portable/attachments_portable.json"] = """{"version":2,"entries":[{
            "parentSecureItemId":2,"payloadPath":"attachments_portable/cover.bin","fileName":"cover.jpg",
            "mimeType":"image/jpeg","sizeBytes":3,"createdAt":10,"updatedAt":20}]}""".encodeToByteArray()
        val bytes = byteArrayOf(1, 2, 3)
        files["attachments_portable/cover.bin"] = bytes
        val service = SecureVaultService(Storage(), JvmVaultCrypto(10_000), Blobs())
        try {
            assertIs<VaultCreateResult.Success>(service.create(MASTER))
            val encrypted = PortableBackupCrypto.encrypt(zip(files), MASTER, BackupEncryptionFormat.ENHANCED_V2)
            val preview = service.decodeMonicaAndroidMigration(encrypted, MASTER, 50)
            assertTrue(preview.preview.skippedItems.isEmpty())
            service.importPortableData(preview.data, PortableImportMode.MERGE, 50)
            val item = service.getSecureItems().single()
            val card = assertNotNull(item.bankCard)
            val attachment = item.attachments.single()
            val face = assertNotNull(card.cardFace)
            assertEquals(attachment.fileName, face.imageAttachmentName)
            assertEquals(attachment.id, item.imageReferences.single())
            assertFalse(face.autoMatch)
            val edited = face.copy(imageAttachmentName = attachment.id, layout = VaultCardFaceLayout.CLASSIC, fontWeight = 720, fontWidth = 89)
            service.saveSecureItem(item.copy(bankCard = card.copy(cardFace = edited)), 60)
            service.lock()
            assertIs<VaultOpenResult.Success>(service.unlock(MASTER))
            val exported = exportEncrypted(service.exportPortableData(70))
            assertContentEquals(bytes, exported.getValue("attachments_portable/attachment_0.bin"))
            assertTrue("passwords/password_1.json" in exported)
            val saved = exported.itemPayload("bank_cards/item_2.json")
            val savedFace = saved.getValue("cardFace").jsonObject
            assertEquals(payload["futureCard"], saved["futureCard"])
            assertEquals(payload.getValue("cardFace").jsonObject["futureFace"], savedFace["futureFace"])
            assertEquals(JsonPrimitive(42), savedFace.getValue("crop").jsonObject["futureCrop"])
            val android = AndroidArchiveReference.validatePayload("BANK_CARD", saved.toString())
            val reference = Json.decodeFromJsonElement<CardFaceConfig>(android.getValue("cardFace")).validatedOrNull()
            assertEquals("cover.jpg", reference?.imageAttachmentName)
            assertEquals("Bank", reference?.layout?.name)
            assertEquals(720, reference?.weight)
            assertEquals(89, reference?.width)
            val restored = decodeEncrypted(exported).data.secureItems.single()
            assertEquals(edited.copy(imageAttachmentName = "cover.jpg"), restored.bankCard?.cardFace)
            assertEquals(restored.attachments.single().id, restored.imageReferences.single())
        } finally {
            service.close()
        }
    }

    @Test fun encryptedAndroidOtpModesMatchFixedVectorsAndKeepParametersAndLinksOnExport() {
        val files = filesWithLogin()
        val mobile = """{"otpType":"MOTP","secret":"0123456789abcdef","pin":"1234","period":10,"boundPasswordId":1}"""
        val yandex = """{"otpType":"YANDEX","secret":"$RFC_SECRET","digits":10,"counter":42,"boundPasswordId":1}"""
        val totp = """{"otpType":"TOTP","secret":"$RFC_SECRET","digits":8}"""
        val hotp = """{"otpType":"HOTP","secret":"$RFC_SECRET","counter":3,"algorithm":"SHA256","period":47,"digits":7}"""
        val steam = """{"otpType":"STEAM","secret":"$RFC_SECRET","digits":5}"""
        val payloads = listOf(mobile, yandex, totp, hotp, steam)
        payloads.forEachIndexed { index, text ->
            files["folders/demo/authenticators/totp_$index.json"] = secureRecord(index + 2, Json.parseToJsonElement(text).jsonObject)
        }
        val result = decodeEncrypted(files)
        assertTrue(result.preview.authenticated)
        assertTrue(result.preview.skippedItems.isEmpty())
        val otp = result.data.secureItems.map { it.authenticator!! }
        assertTrue(otp[0].mobileOtpAndroidDigits)
        assertTrue(otp[1].yandexAndroidTotp)
        assertTrue(otp.drop(2).none { it.yandexAndroidTotp || it.mobileOtpAndroidDigits })
        assertEquals("1234", otp[0].pin)
        assertEquals(10, otp[0].period)
        assertEquals(10, otp[1].digits)
        assertEquals(42L, otp[1].counter)
        assertEquals("SHA256", otp[3].algorithm)
        assertEquals(47, otp[3].period)
        assertEquals(7, otp[3].digits)
        assertEquals(3L, otp[3].counter)
        assertTrue(otp.take(2).all { it.boundPasswordId == result.data.entries.single().id })
        val times = listOf(9L, 10L, 59L, 60L)
        assertEquals(listOf("415715", "150901", "398209", "461615"), times.map { generateVaultOtp(otp[0], it) })
        assertEquals(listOf("1284755224", "1284755224", "1094287082", "0137359152"), times.map { generateVaultOtp(otp[1], it) })
        assertEquals("94287082", generateVaultOtp(otp[2], 59))
        assertEquals("PV9M4", generateVaultOtp(otp[4], 59))
        val exported = exportEncrypted(result.data)
        payloads.forEachIndexed { index, text ->
            val payload = exported.itemPayload("totp/item_${index + 2}.json")
            val android = AndroidArchiveReference.validatePayload("TOTP", payload.toString())
            assertEquals(AndroidArchiveReference.validatePayload("TOTP", text), android)
        }
        assertEquals(otp, decodeEncrypted(exported).data.secureItems.map { it.authenticator })
    }

    @Test fun explicitFlagsAndLegacyKmpDefaultsTakePrecedenceAndUnknownOtpSourcesRequireReview() {
        val files = filesWithLogin()
        val mobile = Json.parseToJsonElement("""{"otpType":"MOTP","secret":"0123456789abcdef","pin":"1234"}""").jsonObject
        val yandex = Json.parseToJsonElement("""{"otpType":"YANDEX","secret":"$RFC_SECRET"}""").jsonObject
        val records = listOf(
            JsonObject(mobile + ("mobileOtpAndroidDigits" to JsonPrimitive(false))),
            JsonObject(yandex + ("yandexAndroidTotp" to JsonPrimitive(false))),
            JsonObject(mobile + ("legacyBoundPasswordId" to JsonNull)),
            JsonObject(yandex + ("steamImportSourceJson" to JsonPrimitive(""))),
            JsonObject(mobile + ("mobileOtpAndroidDigits" to JsonPrimitive(true))),
            JsonObject(yandex + ("pin" to JsonPrimitive("1234"))),
        )
        records.forEachIndexed { index, payload -> files["totp/item_$index.json"] = secureRecord(index + 1, payload) }
        val old = Json.parseToJsonElement(secureRecord(7, mobile).decodeToString()).jsonObject
        files["totp/item_7.json"] = JsonObject(old + mapOf("legacyAndroidId" to JsonNull, "imageReferences" to JsonArray(emptyList())))
            .toString().encodeToByteArray()
        val result = decodeEncrypted(files)
        val otp = result.data.secureItems.map { it.authenticator!! }
        for (index in listOf(0, 2, 6)) assertEquals("3982c0", generateVaultOtp(otp[index], 59))
        for (index in listOf(1, 3, 5)) assertEquals(VaultOtpFailure.UNSUPPORTED_TYPE, evaluateVaultOtp(otp[index], 59).failure)
        assertEquals("398209", generateVaultOtp(otp[4], 59))
        assertEquals("1234", otp[5].pin)
        assertEquals("OTP_MODE", result.preview.skippedItems.single().itemType)
        assertFalse("fixture" in result.preview.skippedItems.single().title)
        val restored = decodeEncrypted(exportEncrypted(result.data))
        assertEquals(otp, restored.data.secureItems.map { it.authenticator })
        val ambiguous = decoder().decodeOriginalAndroidBackup(zip(mapOf(
            "authenticators/mobile.json" to secureRecord(1, mobile),
            "authenticators/yandex.json" to secureRecord(2, yandex),
        )), "", 100)
        assertEquals(listOf("OTP_MODE", "OTP_MODE"), ambiguous.preview.skippedItems.map { it.itemType })
        assertTrue(ambiguous.data.secureItems.map { it.authenticator!! }.none { it.yandexAndroidTotp || it.mobileOtpAndroidDigits })
        val foreign = decodeEncrypted(mapOf(
            "database_export.json" to """{"version":1,"source":"OTHER"}""".encodeToByteArray(),
            "totp/item_1.json" to secureRecord(1, mobile),
            "totp/item_2.json" to secureRecord(2, yandex),
        ))
        assertEquals(listOf("OTP_MODE", "OTP_MODE"), foreign.preview.skippedItems.map { it.itemType })
        assertTrue(foreign.data.secureItems.map { it.authenticator!! }.none { it.yandexAndroidTotp || it.mobileOtpAndroidDigits })
    }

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

    private fun filesWithLogin() = linkedMapOf(
        "folders/demo/passwords/password_1.json" to
            """{"id":1,"title":"Login","username":"demo","password":"fixture","createdAt":10,"updatedAt":20}""".encodeToByteArray(),
    )

    private fun secureRecord(id: Int, payload: JsonObject, images: String = "") = buildJsonObject {
        put("id", id)
        put("title", "fixture-$id")
        put("createdAt", 10)
        put("updatedAt", 20)
        put("itemData", payload.toString())
        put("imagePaths", images)
    }.toString().encodeToByteArray()

    private fun decodeEncrypted(files: Map<String, ByteArray>): MonicaAndroidMigrationResult {
        val encrypted = PortableBackupCrypto.encrypt(zip(files), MASTER, BackupEncryptionFormat.ENHANCED_V2)
        return decoder().decodeOriginalAndroidBackup(encrypted, MASTER, 100)
    }

    private fun exportEncrypted(data: PortableVaultData): Map<String, ByteArray> {
        val encrypted = decoder().encodeOriginalAndroidBackup(encodeAndroidArchive(data), MASTER, AndroidBackupFormat.ENHANCED_V2)
        return unzip(PortableBackupCrypto.decrypt(encrypted, MASTER))
    }

    private fun Map<String, ByteArray>.itemPayload(path: String): JsonObject {
        val entry = Json.parseToJsonElement(getValue(path).decodeToString()).jsonObject
        return Json.parseToJsonElement(entry.getValue("itemData").jsonPrimitive.content).jsonObject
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
    private companion object {
        const val MASTER = "Synthetic-中文-é-🔒!"
        const val RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    }
}
