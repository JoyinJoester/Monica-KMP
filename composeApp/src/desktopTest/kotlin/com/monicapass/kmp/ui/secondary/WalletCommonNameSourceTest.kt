package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.password.EmbeddedWalletContent
import com.monicapass.kmp.ui.password.EntryContentFields
import kotlinx.serialization.json.*
import kotlin.test.*

class WalletCommonNameSourceTest {
    @Test fun allExplicitLocalSourcesContributeFrequencyAndDocumentNameFallback() {
        val fields = listOf(
            scalar("contact", EntryContentFields.key("CONTACT", "fullName"), "Bea"),
            scalar("address", EntryContentFields.key("ADDRESS", "fullName"), "Cara"),
            embedded("bank", EmbeddedWalletContent.Kind.BANK_CARD, Json.encodeToJsonElement(VaultBankCardData("4111", "Dana", "12", "2030")).jsonObject),
            embedded("doc", EmbeddedWalletContent.Kind.DOCUMENT, Json.encodeToJsonElement(VaultDocumentData(VaultDocumentType.ID_CARD, "ID", "", firstName = "Eli", middleName = "F", lastName = "G")).jsonObject),
            embedded("addr", EmbeddedWalletContent.Kind.ADDRESS, Json.encodeToJsonElement(VaultBillingAddressData(fullName = "Fay")).jsonObject),
        )
        val entries = listOf(VaultEntry("owner", "Owner", "user", "never-index-password", creditCardHolder = "Alex", customFields = fields))
        val items = listOf(card("card", "alex"), document("doc", "BEA"),
            VaultSecureItem("addr", VaultSecureItemType.BILLING_ADDRESS, "Address", billingAddress = VaultBillingAddressData(fullName = "Cara")),
            document("fallback", "").let { it.copy(document = it.document!!.copy(firstName = "Eli", middleName = "F", lastName = "G")) })
        val templates = listOf(VaultCommonAccountTemplate("template", "NAME", " Alex "))
        val result = collectWalletCommonNames(entries, items, templates, "Name")
        assertEquals(mapOf("Alex" to 3, "Bea" to 2, "Cara" to 2, "Dana" to 1, "Eli F G" to 2, "Fay" to 1), result.candidates.associate { it.value to it.uses })
        assertEquals(listOf("Bea", "Cara", "Eli F G", "Dana", "Fay"), result.analyzed.map { it.value })
        assertEquals(listOf("Alex"), result.templates.map { it.content })
    }

    @Test fun archivedDeletedProvidersUnknownAndMismatchedContentNeverContribute() {
        val excluded = listOf(VaultEntry("deleted", "Deleted", "", "", creditCardHolder = "Deleted", isDeleted = true),
            VaultEntry("archived", "Archived", "", "", creditCardHolder = "Archived", isArchived = true),
            VaultEntry("keepass", "KeePass", "", "", creditCardHolder = "KeePass", keepassDatabaseId = 1),
            VaultEntry("bw", "BW", "", "", creditCardHolder = "Bitwarden", bitwardenVaultId = 1),
            VaultEntry("mdbx", "MDBX", "", "", creditCardHolder = "MDBX", mdbxDatabaseId = 1),
            VaultEntry("ambiguous", "Both", "", "", creditCardHolder = "Ambiguous", keepassDatabaseId = 1, bitwardenVaultId = 2))
        val valid = embedded("valid", EmbeddedWalletContent.Kind.BANK_CARD, Json.encodeToJsonElement(VaultBankCardData("4111", "Hidden", "", "")).jsonObject)
        val unknown = Json.parseToJsonElement(valid.value).jsonObject.let { JsonObject(it + ("version" to JsonPrimitive(99))) }.toString()
        val owner = VaultEntry("owner", "Local", "secret-user", "secret-password", creditCardNumber = "4111111111111111", creditCardCVV = "123", creditCardHolder = " MDK|unreadable", customFields = listOf(
            valid.copy(id = "future", value = unknown), valid.copy(id = "broken", value = "{broken"),
            valid.copy(id = "mismatch", title = EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.DOCUMENT)),
            scalar("arbitrary", "fullName", "Arbitrary"), scalar("nested", "private-json", "{\"fullName\":\"Secret\"}"),
            scalar("encrypted-contact", EntryContentFields.key("CONTACT", "fullName"), "V2|unreadable"),
            scalar("encrypted-address", EntryContentFields.key("ADDRESS", "fullName"), "C2|unreadable")))
        val items = listOf(card("deleted-card", "Deleted card").copy(isDeleted = true),
            card("provider-card", "Provider card").copy(bitwardenVaultId = 1),
            document("provider-doc", "Provider doc").copy(mdbxDatabaseId = 1))
        val result = collectWalletCommonNames(excluded + owner, items, listOf(VaultCommonAccountTemplate("password", "PASSWORD", "Template password")), "Name")
        assertTrue(result.candidates.isEmpty())
        assertTrue(result.templates.isEmpty())
    }

    @Test fun templateNormalizationIsDistinctFromFrequencyGrouping() {
        val templates = listOf(VaultCommonAccountTemplate("a", "NAME", "  Alice   Smith  "),
            VaultCommonAccountTemplate("b", "姓名", "alice Smith"), VaultCommonAccountTemplate("c", "Nom", "Jean"),
            VaultCommonAccountTemplate("d", "ACCOUNT", "Wrong"))
        val result = collectWalletCommonNames(emptyList(), listOf(card("a", "Alice Smith"), card("b", "Alice  Smith")), templates, "Nom")
        assertEquals(listOf("Alice Smith", "Jean"), result.templates.map { it.content })
        assertEquals(4, result.candidates.size, "Internal whitespace remains distinct in the original frequency index")
        assertTrue(result.analyzed.isEmpty(), "Template equality collapses whitespace across every analyzed spelling")
        assertTrue(result.hasTemplate(" ALICE\tSMITH "))
    }

    @Test fun focusedMatchingUsesPrefixFrequencyLengthAndThreeResultLimit() {
        val result = CommonNameSuggestions(listOf("Joann", "Joann", "Joann", "Ann Z", "Ann Z", "Ann A", "Ann A", "Ann B", "Ann B", "Ann Long", "Ann"), emptyList(), "Name")
        assertEquals(listOf("Ann A", "Ann B", "Ann Z"), result.match(" Ann ").map { it.value })
        assertEquals(listOf("Ann A", "Ann B", "Ann Z", "Ann Long", "Joann"), result.match("Ann", 10).map { it.value })
        assertTrue(result.match("").isEmpty())
        assertTrue(result.match("Ann", 0).isEmpty())
        assertEquals(listOf("Joann"), result.match("joAN").map { it.value })
    }

    private fun scalar(id: String, title: String, value: String) = VaultCustomField(id, title, value)
    private fun embedded(id: String, kind: EmbeddedWalletContent.Kind, data: JsonObject) =
        VaultCustomField(id, EmbeddedWalletContent.fieldName(kind), EmbeddedWalletContent.create(kind, id, data, id = id).encode(), true)
    private fun card(id: String, name: String) = VaultSecureItem(id, VaultSecureItemType.BANK_CARD, id, bankCard = VaultBankCardData("4111", name, "", ""))
    private fun document(id: String, name: String) = VaultSecureItem(id, VaultSecureItemType.DOCUMENT, id, document = VaultDocumentData(VaultDocumentType.ID_CARD, "ID", name))
}
