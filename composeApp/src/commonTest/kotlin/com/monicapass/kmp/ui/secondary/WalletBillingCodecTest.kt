package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.WalletBillingCodec
import com.monicapass.kmp.domain.formatWalletBillingAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class WalletBillingCodecTest {
    @Test fun editingOneBillingFieldPreservesUnknownNativeData() {
        val raw = """{"streetAddress":"First","city":"City","extra":{"verified":true}}"""
        val edited = WalletBillingCodec.fields(WalletBillingCodec.edit(raw, "streetAddress", "Second"))
        assertEquals("Second", WalletBillingCodec.value(edited, "streetAddress"))
        assertEquals("City", WalletBillingCodec.value(edited, "city"))
        assertEquals(Json.parseToJsonElement(raw).jsonObject["extra"], edited["extra"])
    }

    @Test fun applyingSavedAddressIncludesTheThirdLineAndDistrict() {
        val saved = VaultBillingAddressData(streetAddress = "First", apartment = "Second", addressLine3 = "Third",
            district = "West", city = "Town", stateProvince = "State", postalCode = "12345", country = "US")
        val raw = WalletBillingCodec.useCommon("""{"extra":{"verified":true}}""", saved)
        assertEquals("First\nSecond\nThird\nWest, Town, State\n12345 US", formatWalletBillingAddress(raw))
        assertEquals("""{"verified":true}""", WalletBillingCodec.fields(raw)["extra"].toString())
        assertEquals("", formatWalletBillingAddress("{}"))
        assertEquals("Third", formatWalletBillingAddress("""{"city":{},"address3":"Third"}"""))
        assertEquals("Legacy street", formatWalletBillingAddress("Legacy street"))
    }

    @Test fun editingAndClearingLegacyAliasesMatchesDetailDisplay() {
        val raw = """{"addressLine1":"First","address3":"Third","province":"North","zip":"12345"}"""
        val fields = WalletBillingCodec.fields(raw)
        assertEquals("First", WalletBillingCodec.value(fields, "streetAddress"))
        assertEquals("Third", WalletBillingCodec.value(fields, "addressLine3"))
        assertEquals("North", WalletBillingCodec.value(fields, "stateProvince"))
        val edited = WalletBillingCodec.edit(raw, "addressLine3", "")
        assertEquals("First\nNorth\n12345", formatWalletBillingAddress(edited))
        val replaced = WalletBillingCodec.useCommon(edited, VaultBillingAddressData(city = "Town"))
        assertEquals("Town", formatWalletBillingAddress(replaced))
    }

    @Test fun legacyPlainTextRemainsEditableWithoutBeingDropped() {
        assertEquals("Legacy street", WalletBillingCodec.value(WalletBillingCodec.fields("Legacy street"), "streetAddress"))
        val edited = WalletBillingCodec.fields(WalletBillingCodec.edit("Legacy street", "city", "Town"))
        assertEquals("Legacy street", WalletBillingCodec.value(edited, "streetAddress"))
        assertEquals("Town", WalletBillingCodec.value(edited, "city"))
    }
}
