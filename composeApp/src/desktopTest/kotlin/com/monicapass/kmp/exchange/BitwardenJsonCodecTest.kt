package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultSecureItemType
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BitwardenJsonCodecTest {
    @Test fun matchingRulesAndPreciseHistorySurviveProtectedStorageAndEdits() {
        val stamp = "2026-07-19T12:11:12.1234567+02:00"
        val rows = (listOf(null) + (0..5)).mapIndexed { index, mode ->
            buildJsonObject { put("uri", "https://example.test/${index % 4}"); put("match", mode?.let(::JsonPrimitive) ?: JsonNull) }
        }
        val text = """{"items":[{"type":1,"id":"a","name":"test","login":{"uris":$rows},
            "passwordHistory":[{"password":"old","lastUsedDate":"$stamp"},{"password":"older","lastUsedDate":"1000"}]}]}"""
        val data = BitwardenJsonCodec.decode(text.encodeToByteArray(), 1, 42).checkedImport()
        val restored = PortableVaultCodec.decodeProtectedPayload(PortableVaultCodec.encodeProtectedPayload(data))
        val entry = restored.entries.single()
        assertEquals(kotlin.time.Instant.parse(stamp).toEpochMilliseconds(), entry.passwordHistory.first().lastUsedAtEpochMillis)
        assertEquals(1000L, entry.passwordHistory.last().lastUsedAtEpochMillis)
        assertFalse("https://example.test/3" in entry.hostMatchWebsites)
        val saved = com.monicapass.kmp.vault.savedPasswordEntry(entry.copy(title = "edited", customFields = emptyList()), entry, 43, 5) { "unused" }
        val result = Json.parseToJsonElement(BitwardenJsonCodec.encode(data.copy(entries = listOf(saved))).decodeToString())
            .jsonObject.getValue("items").jsonArray.single().jsonObject
        assertEquals(JsonArray(rows), result.getValue("login").jsonObject.getValue("uris"))
        assertTrue(result.getValue("fields").jsonArray.isEmpty())
        assertEquals(listOf(stamp, "1970-01-01T00:00:01Z"), result.getValue("passwordHistory").jsonArray.map {
            it.jsonObject.getValue("lastUsedDate").jsonPrimitive.content
        })
        val future = entry.copy(customFields = entry.customFields.map { it.copy(value = """{"version":2}""") })
        assertTrue(future.hostMatchWebsites.isEmpty())
        kotlin.test.assertFails { BitwardenJsonCodec.encode(data.copy(entries = listOf(future))) }
        kotlin.test.assertFails { BitwardenJsonCodec.decode(text.replace("\"match\":5", "\"match\":9").encodeToByteArray(), 1, 42) }
    }

    @Test fun typedFieldsAndUnknownExtensionsRoundTripWithoutReplayingOldValues() {
        val fields = """[{"name":"flag","value":"true","type":2},{"name":"linked","value":null,"type":3,"linkedId":100,"future":7}]"""
        val text = """{"items":[{"name":"test","type":1,"futureItem":true,"fields":$fields,
            "login":{"username":"before","futureLogin":10,"uris":[{"uri":"https://a.test","futureUri":1},{"uri":"https://b.test","futureUri":2}]}}]}"""
        val data = BitwardenJsonCodec.decode(text.encodeToByteArray(), 1, 1).checkedImport()
        val old = data.entries.single()
        val updated = com.monicapass.kmp.vault.savedPasswordEntry(old.copy(username = "after", website = "https://b.test",
            websites = emptyList()), old, 2, 5) { "unused" }
        val root = Json.parseToJsonElement(BitwardenJsonCodec.encode(data.copy(entries = listOf(updated))).decodeToString())
        val item = root.jsonObject.getValue("items").jsonArray.single().jsonObject
        assertEquals(Json.parseToJsonElement(fields), item["fields"])
        assertEquals(JsonPrimitive(true), item["futureItem"])
        val login = item.getValue("login").jsonObject
        assertEquals(JsonPrimitive("after"), login["username"])
        assertEquals(JsonPrimitive(10), login["futureLogin"])
        assertEquals(JsonPrimitive(2), login.getValue("uris").jsonArray.single().jsonObject["futureUri"])
    }

    @Test fun unknownCipherCannotSilentlyBecomeAPartialImport() {
        val result = BitwardenJsonCodec.decode(fixture(), 1, 42)
        assertFailsWith<TransferBlocked> { result.checkedImport() }
    }

    @Test fun p384RoundTripsAndMislabeledOrLossyKeysAreRejected() {
        val crypto = com.monicapass.kmp.passkey.PortablePasskeyCrypto
        val target = com.monicapass.kmp.passkey.PasskeyStorage.BITWARDEN
        assertEquals(-35, crypto.select(listOf(-48, -51, -35, -7), target))
        kotlin.test.assertFails { crypto.select(listOf(-48, -49, -50), target) }
        val p384 = crypto.generate(-35)
        val json = fixture().decodeToString().replace(keys.privatePkcs8, p384.privatePkcs8)
            .replace(keys.publicSpki, p384.publicSpki).replace("P-256", "P-384")
        fun read(text: String) = BitwardenJsonCodec.decode(text.encodeToByteArray(), 42, 2000).data
        val data = read(json)
        val key = data.passkeys.single()
        assertEquals(-35, key.publicKeyAlgorithm)
        val material = mapOf(key.id to p384.privatePkcs8)
        val roundTrip = read(BitwardenJsonCodec.encode(data, material).decodeToString()).passkeys.single()
        assertTrue(roundTrip.privateKeyPkcs8 == key.privateKeyPkcs8)
        assertEquals(-35, roundTrip.publicKeyAlgorithm)
        kotlin.test.assertFails { read(json.replace("P-384", "P-256")) }
        kotlin.test.assertFails { read(json.replace("ECDSA", "ML-DSA-44")) }
        for (bad in listOf(key.copy(publicKeyAlgorithm = -51), key.copy(publicKeyAlgorithm = -48),
            key.copy(fido2Extensions = kotlinx.serialization.json.JsonPrimitive("unknown")), key.copy(signCount = 1))) {
            kotlin.test.assertFails { BitwardenJsonCodec.encode(data.copy(passkeys = listOf(bad)), material) }
        }
    }

    private val keys = com.monicapass.kmp.passkey.PortablePasskeyCrypto.generate()
    private fun fixture() = checkNotNull(javaClass.classLoader.getResourceAsStream("fixtures/bitwarden-standard.json"))
        .use { it.readBytes().decodeToString() }
        .replace("private-jwk-material", keys.privatePkcs8).replace("public-cose-key", keys.publicSpki)
        .replace("\"counter\": \"7\"", "\"counter\": \"0\"").encodeToByteArray()

    @Test
    fun standardExportMapsAllSupportedCipherTypesAndRemoteOwnership() {
        val encoded = fixture()

        val result = BitwardenJsonCodec.decode(encoded, vaultId = 42, importedAtEpochMillis = 2_000)

        assertEquals(listOf("cipher-unknown"), result.skippedCipherIds)
        assertEquals(1, result.data.categories.size)
        assertEquals("bitwarden-folder:folder-work", result.data.categories.single().id)
        assertEquals(42, result.data.categories.single().bitwardenVaultId)
        assertEquals("folder-work", result.data.categories.single().bitwardenFolderId)

        val login = result.data.entries.single()
        assertEquals("Example Login", login.title)
        assertEquals(listOf("https://example.com", "androidapp://com.example.app"), login.allWebsites)
        assertEquals("old-password", login.passwordHistory.single().password)
        assertTrue(login.customFields.single { !it.isInternalMonicaField() }.isProtected)
        assertEquals(42, login.bitwardenVaultId)
        assertEquals("cipher-login", login.bitwardenCipherId)
        assertEquals("folder-work", login.bitwardenFolderId)
        assertEquals("2026-07-20T10:11:12.000Z", login.bitwardenRevisionDate)
        assertFalse(login.bitwardenLocalModified)
        assertEquals("attachment-1", login.attachments.single().bitwardenAttachmentId)
        assertEquals("https://vault.bitwarden.test/attachment-1", login.attachments.single().bitwardenUrl)
        assertEquals("encrypted-file-key", login.attachments.single().bitwardenFileKeyEnc)

        assertEquals(
            setOf(VaultSecureItemType.NOTE, VaultSecureItemType.BANK_CARD, VaultSecureItemType.DOCUMENT),
            result.data.secureItems.map { it.itemType }.toSet(),
        )
        val card = result.data.secureItems.single { it.itemType == VaultSecureItemType.BANK_CARD }
        assertEquals("4111111111111111", card.bankCard?.cardNumber)
        assertEquals("folder-work", card.bitwardenFolderId)
        val identity = result.data.secureItems.single { it.itemType == VaultSecureItemType.DOCUMENT }
        assertEquals("Alice Q Example", identity.document?.fullName)
        assertEquals("District", identity.document?.address3)

        val material = result.passkeyMaterials.single()
        assertTrue(keys.privatePkcs8 == material.privateKeyValue)
        assertEquals(-7, material.passkey.publicKeyAlgorithm)
        assertEquals(keys.publicSpki, material.passkey.publicKey)
        assertTrue(material.passkey.software && material.passkey.privateKeyReference.isEmpty())
        assertEquals(0L, material.passkey.signCount)
        assertTrue(material.passkey.isDiscoverable)
    }

    @Test
    fun encodedPortableDataCanBeDecodedWithoutLosingSupportedValues() {
        val fixture = fixture()
        val importResult = BitwardenJsonCodec.decode(fixture, vaultId = 42, importedAtEpochMillis = 2_000)
        val imported = importResult.data
        val privateKeys = importResult.passkeyMaterials.associate { it.passkey.id to it.privateKeyValue }

        val decoded = BitwardenJsonCodec.decode(
            BitwardenJsonCodec.encode(imported, privateKeys),
            vaultId = 42,
            importedAtEpochMillis = 3_000,
        ).data

        assertEquals(imported.entries.single().title, decoded.entries.single().title)
        assertEquals(imported.entries.single().password, decoded.entries.single().password)
        assertEquals(imported.entries.single().passwordHistory.map { it.password }, decoded.entries.single().passwordHistory.map { it.password })
        assertEquals(imported.entries.single().customFields.map { it.value }, decoded.entries.single().customFields.map { it.value })
        assertEquals(imported.secureItems.map { it.itemType }.toSet(), decoded.secureItems.map { it.itemType }.toSet())
        assertEquals(imported.passkeys.single().credentialId, decoded.passkeys.single().credentialId)
        assertEquals(imported.passkeys.single().publicKey, decoded.passkeys.single().publicKey)
    }

    @Test
    fun encryptedExportIsRejectedBeforeReadingItems() {
        val error = assertFailsWith<IllegalArgumentException> {
            BitwardenJsonCodec.decode(
                """{"encrypted":true,"folders":[],"items":[]}""".encodeToByteArray(),
                vaultId = 1,
                importedAtEpochMillis = 1,
            )
        }

        assertTrue(error.message.orEmpty().contains("Encrypted Bitwarden JSON"))
    }

    @Test
    fun passkeyExportRequiresPrivateKeyMaterial() {
        val fixture = fixture()
        val imported = BitwardenJsonCodec.decode(fixture, vaultId = 42, importedAtEpochMillis = 2_000).data

        assertFailsWith<IllegalArgumentException> {
            BitwardenJsonCodec.encode(imported)
        }
    }
}
