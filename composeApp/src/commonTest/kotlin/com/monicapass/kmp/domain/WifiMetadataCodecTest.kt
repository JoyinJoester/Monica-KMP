package com.monicapass.kmp.domain

import kotlinx.serialization.json.*
import kotlin.test.*

class WifiMetadataCodecTest {
    @Test
    fun escapedQrBecomesEditableJsonAndRetainsEveryOriginalExtension() {
        val raw = "WIFI:T:WPA;S:Office\\;West;P:a\\:b\\\\c;H:true;VENDOR:anything\\;else;;"
        val entry = assertIs<QrImportPreview.Password>(parseQrImport(raw, { "wifi" }, 1)).entry
        val original = assertNotNull(WifiMetadataCodec.read(entry.wifiMetadata))
        assertEquals("Office;West", entry.title)
        assertEquals("a:b\\c", entry.password)
        assertEquals("WPA_WPA2", original.getValue("security").jsonPrimitive.content)
        assertTrue(original.getValue("hiddenNetwork").jsonPrimitive.boolean)
        val edited = assertNotNull(WifiMetadataCodec.read(WifiMetadataCodec.update(entry.wifiMetadata, "ssid", JsonPrimitive("New"))))
        assertEquals(raw, edited.getValue(WifiMetadataCodec.ORIGINAL_QR).jsonPrimitive.content)
        assertEquals("New", edited.getValue("ssid").jsonPrimitive.content)
        assertEquals(original.filterKeys { it != "ssid" }, edited.filterKeys { it != "ssid" })
    }

    @Test
    fun legacyQrIsReadableWithoutMutatingItsStoredRepresentation() {
        val raw = "WIFI:T:nopass;S:Open;H:false;EXT:preserve;;"
        val entry = VaultEntry("old", "Old", "", "", loginType = VaultEntry.LOGIN_TYPE_WIFI, wifiMetadata = raw)
        assertEquals("NONE", assertNotNull(WifiMetadataCodec.read(raw)).getValue("security").jsonPrimitive.content)
        assertEquals(raw, PasswordEntryDraft.fromEntry(entry).copy(title = "Rename").toEntry(entry, 2) { error("Existing") }.wifiMetadata)
    }

    @Test
    fun unknownJsonObjectsAndSecurityArePreservedWhenKnownFieldsChange() {
        val raw = """{"ssid":"Network","security":"FUTURE_AUTH","hiddenNetwork":true,"eap":{"method":"FUTURE"},"vendor":[1,{"x":true}]}"""
        val before = Json.parseToJsonElement(raw).jsonObject
        val after = Json.parseToJsonElement(WifiMetadataCodec.update(raw, "ssid", JsonPrimitive("Changed"))).jsonObject
        assertEquals(before.filterKeys { it != "ssid" }, after.filterKeys { it != "ssid" })
    }

    @Test
    fun ambiguousOrUnreadableDataCannotBeSilentlyRewritten() {
        listOf("WIFI:S:A;S:B;;", "WIFI:S:A;H:unknown;;", "WIFI:S:A;P:trailing\\", "{\"ssid\":42}", "{\"hiddenNetwork\":\"true\"}", "opaque-v7").forEach { raw ->
            assertNull(WifiMetadataCodec.read(raw), raw)
            assertFails { WifiMetadataCodec.update(raw, "ssid", JsonPrimitive("Changed")) }
        }
        val opaque = "  future:unreadable bytes  "
        val entry = VaultEntry("opaque", "Unknown", "", "secret", loginType = VaultEntry.LOGIN_TYPE_WIFI, wifiMetadata = opaque)
        assertEquals(opaque, PasswordEntryDraft.fromEntry(entry).copy(title = "Rename").toEntry(entry, 2) { error("Existing") }.wifiMetadata)
    }

    @Test
    fun originalBarcodePasswordAndWhitespaceRemainRecoverable() {
        val entry = VaultEntry("old-barcode", "Old code", "", "  original payload  ", loginType = VaultEntry.LOGIN_TYPE_BARCODE)
        val draft = PasswordEntryDraft.fromEntry(entry)
        assertEquals(entry.password, draft.barcodePayload)
        val edited = draft.copy(barcodePayload = " new payload ").toEntry(entry, 2) { error("Existing") }
        assertEquals(entry.password, edited.password)
        assertEquals(" new payload ", edited.barcodePayload)
        assertEquals(" raw QR ", assertIs<QrImportPreview.Password>(parseQrImport(" raw QR ", { "new" }, 1)).entry.barcodePayload)
    }
}
