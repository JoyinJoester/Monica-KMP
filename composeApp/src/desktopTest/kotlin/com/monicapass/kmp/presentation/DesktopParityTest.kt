package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.secondary.WalletExpiryStatus
import com.monicapass.kmp.ui.secondary.walletExpiryDate
import com.monicapass.kmp.ui.secondary.walletExpiryStatus
import com.monicapass.kmp.vault.*
import java.awt.datatransfer.*
import java.time.LocalDate
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class DesktopParityTest {
    @Test fun tagsPreserveUnknownFieldsAndMatchAllSelectedValues() {
        val future = VaultCustomField("tags-0", PasswordTags.FIELD, "tags:future")
        val fields = PasswordTags.update(listOf(future), " Work, 私人；Work， 出差 ")
        assertTrue(fields.last().isProtected)
        assertEquals(listOf("Work", "私人", "出差"), PasswordTags.read(fields))
        assertEquals(listOf(future), PasswordTags.update(fields, ""))
        val entry = VaultEntry("p", "test", "user", "secret", customFields = fields)
        val draft = initialCustomizedDraft(entry, UiCustomizationPreferences())
        assertEquals(fields, draft.withSeparatedUsername("", emptyList()).customFields)
        assertTrue(editablePasswordCustomFields(draft.customFields).isEmpty())
        val session = IndependentCredentialSession.start(draft, listOf(entry), "", "attachment-owner")
        assertEquals(fields, session.accounts.first().draft.customFields)
        assertTrue(session.accounts.last().draft.customFields.isEmpty())
        assertTrue(session.common.customFields.isEmpty())
    }

    @Test fun expiryUsesCalendarBoundaries() {
        val card = VaultSecureItem("a", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("", "", "2", "24"))
        assertEquals(LocalDate.of(2024, 2, 29), walletExpiryDate(card))
        assertNull(walletExpiryDate(card.copy(isArchived = true)))
        val bank = requireNotNull(card.bankCard)
        assertNull(walletExpiryDate(card.copy(bankCard = bank.copy(expiryMonth = "13"))))
        val doc = VaultSecureItem("b", VaultSecureItemType.DOCUMENT, "ID",
            document = VaultDocumentData(VaultDocumentType.ID_CARD, "", "", expiryDate = "2026/12/31"))
        assertEquals(LocalDate.of(2026, 12, 31), walletExpiryDate(doc))
        assertNull(walletExpiryDate(doc.copy(isDeleted = true)))
        val document = requireNotNull(doc.document)
        val leapDay = LocalDate.of(2024, 2, 29)
        for (date in listOf("2024.2.29", "2024-02-29", "2024年2月29日", "20240229")) {
            assertEquals(leapDay, walletExpiryDate(doc.copy(document = document.copy(expiryDate = date))))
        }
        for (date in listOf("2023-02-29", "2024/2.29", "0000-01-01", "")) {
            assertNull(walletExpiryDate(doc.copy(document = document.copy(expiryDate = date,
                walletTemplate = "REWARDS", walletFields = mapOf("pointsExpiry" to "2024-02-29")))))
        }
        assertNull(walletExpiryDate(card.copy(bankCard = bank.copy(expiryMonth = "+2"))))
        assertNull(walletExpiryDate(card.copy(bankCard = bank.copy(expiryYear = "0000"))))
        assertEquals(WalletExpiryStatus.EXPIRED, walletExpiryStatus(leapDay.minusDays(1), leapDay))
        assertEquals(WalletExpiryStatus.TODAY, walletExpiryStatus(leapDay, leapDay))
        assertEquals(WalletExpiryStatus.SOON, walletExpiryStatus(leapDay.plusDays(30), leapDay))
        assertEquals(WalletExpiryStatus.VALID, walletExpiryStatus(leapDay.plusDays(31), leapDay))
    }

    @Test fun screenshotAndFileUseAnIsolatedImageClipboard() {
        val clipboard = Clipboard("synthetic")
        assertNull(decodeClipboardBarcode(clipboard))
        val png = renderQrCodePng("synthetic-code", 256)
        val image = ImageIO.read(png.inputStream())
        clipboard.setContents(object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
            override fun getTransferData(flavor: DataFlavor) = image
        }, null)
        assertEquals("synthetic-code", decodeClipboardBarcode(clipboard)?.rawValue)
        assertEquals("synthetic-code", decodeBarcodeImage(png)?.rawValue)
    }

    @Test fun timelineAndSearchRevalidateAfterReopen() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto())
        try {
            vault.create("test-master-1234")
            vault.saveEntry(VaultEntry("same", "Example", "account", "first", notes = "old"), 1)
            vault.saveEntry(vault.getAll().single().copy(password = "second", notes = "new"), 2)
            vault.saveSecureItem(VaultSecureItem("same", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("hidden", listOf("tag"))), 3)
            val rows = vault.localSearchSummaries()
            assertEquals(2, rows.map { it.identity }.distinct().size)
            assertEquals("tag", rows.single { it.localType == LocalSearchType.SECURE }.username)
            vault.lock()
            assertFails { vault.loginNoteHistory() }
            assertIs<VaultOpenResult.Success>(vault.unlock("test-master-1234"))
            val entry = vault.getAll().single()
            val events = loginActivities(listOf(entry), vault.loginNoteHistory())
            assertEquals(listOf(2L, 2L, 1L), events.map { it.time })
            val note = events.single { it.note != null }.note!!
            assertEquals("old", note.text)
            vault.savePasswordProject(listOf(entry.copy(notes = note.text)), setOf(entry.id), 4, expectedEntries = listOf(entry), expectedNoteVersion = note)
            assertEquals("second", vault.getAll().single().password)
            assertEquals("new", vault.loginNoteHistory().getValue(entry.id).first().text)
            assertFails { vault.savePasswordProject(listOf(entry), setOf(entry.id), 5, expectedEntries = listOf(entry)) }
            val latest = vault.getAll().single()
            vault.deleteLoginNoteVersion(latest, note, vault.sessionGeneration)
            assertFails { vault.savePasswordProject(listOf(latest.copy(notes = note.text)), setOf(latest.id), 6,
                expectedEntries = listOf(latest), expectedNoteVersion = note) }
            assertNotEquals(rows.first().revision, vault.localSearchSummaries(rows.first()).single().revision)
        } finally { vault.close() }
    }

    @Test fun tokenReviewSkipsUnsupportedAndDuplicateRecords() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto())
        try {
            vault.create("test-master-1234")
            val payload = buildJsonObject {
                put("schema", "monica.api-token.v1"); put("provider", "Demo"); put("api_base", ""); put("token", "synthetic-token")
            }
            val raw = buildJsonArray {
                add(buildJsonObject { put("title", "Demo"); put("payload", payload.toString()); put("metadata", "{}") })
                add(buildJsonObject { put("title", "Unknown") })
            }
            val encoded = Base64.getEncoder().encodeToString(raw.toString().encodeToByteArray())
            val archive = AndroidTokenArchive(encoded, emptyList())
            val review = archive.review(vault.importTarget())
            assertEquals(1, review.skipped)
            val data = archive.project(review.rows.single(), "new", 1)
            val fields = data.entries.single().customFields
            assertTrue(fields.all { it.isProtected })
            assertEquals("synthetic-token", PasswordContentBlocks.read(fields).single().block!!.value("token"))
            vault.importPortableData(data, PortableImportMode.MERGE, 1, review.target)
            assertFails { vault.importPortableData(data, PortableImportMode.MERGE, 2, review.target) }
            assertTrue(AndroidTokenArchive(encoded, vault.getAll()).review(vault.importTarget()).rows.isEmpty())
        } finally { vault.close() }
    }
}
