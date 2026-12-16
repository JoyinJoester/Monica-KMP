package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.domain.PasswordUrlRules.Mode
import com.monicapass.kmp.domain.PasswordUrlRules.Rule
import com.monicapass.kmp.vault.savedPasswordEntry
import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordUrlEditorTest {
    private val url = "https://site.invalid/signin"
    private val rules = listOf(Rule(url, Mode.NEVER), Rule(url, Mode.NEVER), Rule("https://second.invalid", Mode.HOST))
    private val source = VaultEntry("item", "Example", "account", "", website = url,
        customFields = listOf(VaultCustomField("urls", PasswordUrlRules.FIELD, PasswordUrlRules.encode(rules), isProtected = true)),
        bitwardenUriExtras = rules.indices.map { index -> buildJsonObject { put("future", index) } })

    private fun save(draft: PasswordEntryDraft, original: VaultEntry = source): VaultEntry {
        val mapped = draft.withSeparatedUsername("", emptyList()).toEntry(original, 2) { error("unexpected creation") }
        return savedPasswordEntry(mapped, original, 2, 5) { error("unexpected history") }
    }

    @Test fun editsKeepUnknownFieldsOnTheCorrectOccurrence() {
        val draft = initialCustomizedDraft(source, UiCustomizationPreferences())
        assertTrue(draft.customFields.isEmpty())
        val rows = draft.urlEditor!!.rows
        assertEquals(rules.map { it.url }, rows.map { it.url })
        val saved = save(draft.withUrlEditor(PasswordUrlEditor(listOf(rows[2], rows[1].copy(mode = Mode.EXACT), UrlEditorRow("new.invalid")))))
        assertEquals(listOf(rules[2], Rule(url, Mode.EXACT), Rule("new.invalid", Mode.DEFAULT)), PasswordUrlRules.read(saved.customFields))
        assertEquals(listOf(source.bitwardenUriExtras[2], source.bitwardenUriExtras[1], JsonObject(emptyMap())), saved.bitwardenUriExtras)
        assertTrue(saved.customFields.single().isProtected)
        assertEquals(rules[2].url, saved.website)
        assertEquals(listOf(url, "new.invalid"), saved.websites)
    }

    @Test fun unrelatedEditPreservesAndroidProjectionAndRemovingLastRowCannotRestoreTheOldRule() {
        val draft = initialCustomizedDraft(source, UiCustomizationPreferences())
        val saved = save(draft.copy(title = "Renamed"))
        assertEquals(source.customFields, saved.customFields)
        assertEquals(source.websites, saved.websites)
        val cleared = save(draft.withUrlEditor(PasswordUrlEditor(listOf(UrlEditorRow()))))
        assertTrue(cleared.allWebsites.isEmpty())
        assertTrue(cleared.bitwardenUriExtras.isEmpty())
        assertEquals(emptyList(), PasswordUrlRules.read(cleared.customFields))
    }

    @Test fun unreadableOrConflictingRulesAndInvalidRe2BlockSaving() {
        val field = source.customFields.single()
        for (fields in listOf(listOf(field.copy(value = "{}")), listOf(field, field.copy(id = "other", value = PasswordUrlRules.encode(rules.take(1)))))) {
            val draft = initialCustomizedDraft(source.copy(customFields = fields), UiCustomizationPreferences())
            assertFalse(draft.canSave)
            assertFalse(draft.urlEditor!!.readable)
        }
        val draft = PasswordEntryDraft(title = "Pattern")
        fun pattern(value: String) = draft.withUrlEditor(PasswordUrlEditor(listOf(UrlEditorRow(value, Mode.REGEX))))
        assertFalse(pattern("(?=unsupported)").canSave)
        assertFalse(pattern("x".repeat(2049)).canSave)
        assertTrue(pattern("^https://example[.]invalid/").canSave)
    }
}
