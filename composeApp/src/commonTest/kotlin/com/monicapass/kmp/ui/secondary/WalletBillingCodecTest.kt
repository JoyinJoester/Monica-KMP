package com.monicapass.kmp.ui.secondary

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class WalletBillingCodecTest {
    @Test fun editingOneBillingFieldPreservesUnknownNativeData() {
        val raw = """{"streetAddress":"First","city":"City","extra":{"verified":true}}"""
        val edited = WalletBillingCodec.edit(raw, "streetAddress", "Second")
        assertEquals("Second", WalletBillingCodec.value(edited, "streetAddress"))
        assertEquals("City", WalletBillingCodec.value(edited, "city"))
        assertEquals(Json.parseToJsonElement(raw).jsonObject["extra"], Json.parseToJsonElement(edited).jsonObject["extra"])
    }

    @Test fun legacyPlainTextRemainsEditableWithoutBeingDropped() {
        assertEquals("Legacy street", WalletBillingCodec.value("Legacy street", "streetAddress"))
        val edited = WalletBillingCodec.edit("Legacy street", "city", "Town")
        assertEquals("Legacy street", WalletBillingCodec.value(edited, "streetAddress"))
        assertEquals("Town", WalletBillingCodec.value(edited, "city"))
    }
}
