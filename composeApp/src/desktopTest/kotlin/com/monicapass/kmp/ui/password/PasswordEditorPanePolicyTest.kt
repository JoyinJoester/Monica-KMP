package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.PresetCustomFieldPreference
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordEditorPanePolicyTest {
    @Test
    fun newDraftIncludesPresetDefaultsAndMetadata() {
        val draft = initialCustomizedDraft(
            entry = null,
            customization = UiCustomizationPreferences(
                presetCustomFields = listOf(
                    PresetCustomFieldPreference(
                        id = "recovery",
                        fieldName = "Recovery code",
                        fieldType = PresetCustomFieldPreference.TYPE_PASSWORD,
                        isRequired = true,
                        defaultValue = "starter-code",
                        placeholder = "Enter the recovery code",
                    ),
                ),
            ),
        )

        val field = draft.customFields.single()
        assertEquals("preset-recovery", field.id)
        assertEquals("recovery", field.presetId)
        assertEquals(VaultCustomField.FIELD_TYPE_PASSWORD, field.fieldType)
        assertEquals("Enter the recovery code", field.placeholder)
        assertEquals("starter-code", field.value)
        assertTrue(field.isRequired)
        assertTrue(field.isProtected)
        assertFalse(canDeleteCustomField(field))
    }

    @Test
    fun existingDraftEnrichesMatchingFieldsAndInjectsMissingPresets() {
        val entry = VaultEntry(
            id = "entry",
            title = "Example",
            username = "account",
            password = "secret",
            customFields = listOf(
                VaultCustomField(
                    id = "pin-field",
                    title = "pin",
                    value = "123456",
                    sortOrder = 4,
                ),
                VaultCustomField(
                    id = "recovery-field",
                    title = "Old recovery label",
                    value = "keep-this-value",
                    sortOrder = 5,
                    presetId = "recovery",
                ),
                VaultCustomField(
                    id = "manual-stack",
                    title = VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE,
                    value = "Work",
                    sortOrder = 6,
                ),
            ),
        )
        val draft = initialCustomizedDraft(
            entry = entry,
            customization = UiCustomizationPreferences(
                presetCustomFields = listOf(
                    PresetCustomFieldPreference(
                        id = "pin",
                        fieldName = "PIN",
                        fieldType = PresetCustomFieldPreference.TYPE_NUMBER,
                        isRequired = true,
                        placeholder = "6 digits",
                    ),
                    PresetCustomFieldPreference(
                        id = "recovery",
                        fieldName = "Recovery code",
                        fieldType = PresetCustomFieldPreference.TYPE_PASSWORD,
                    ),
                    PresetCustomFieldPreference(
                        id = "email",
                        fieldName = "Backup email",
                        fieldType = PresetCustomFieldPreference.TYPE_EMAIL,
                        defaultValue = "backup@example.com",
                    ),
                ),
            ),
        )

        assertEquals(3, draft.customFields.size)
        val pin = draft.customFields.first { it.presetId == "pin" }
        assertEquals("pin-field", pin.id)
        assertEquals("123456", pin.value)
        assertEquals("PIN", pin.title)
        assertEquals(VaultCustomField.FIELD_TYPE_NUMBER, pin.fieldType)
        assertEquals("6 digits", pin.placeholder)
        assertTrue(pin.isRequired)

        val recovery = draft.customFields.first { it.presetId == "recovery" }
        assertEquals("recovery-field", recovery.id)
        assertEquals("Recovery code", recovery.title)
        assertEquals("keep-this-value", recovery.value)
        assertTrue(recovery.isProtected)

        val email = draft.customFields.first { it.presetId == "email" }
        assertEquals("backup@example.com", email.value)
        assertEquals(VaultCustomField.FIELD_TYPE_EMAIL, email.fieldType)
        assertEquals(6, email.sortOrder)
        assertFalse(canDeleteCustomField(email))
        assertFalse(draft.customFields.any(VaultCustomField::isInternalMonicaField))
    }

    @Test
    fun requiredValidationUsesFieldMetadata() {
        val missing = missingRequiredCustomFieldNames(
            listOf(
                VaultCustomField(
                    id = "required",
                    title = "Recovery code",
                    value = "",
                    presetId = "recovery",
                    isRequired = true,
                ),
                VaultCustomField(
                    id = "optional",
                    title = "Optional hint",
                    value = "",
                ),
                VaultCustomField(
                    id = "filled",
                    title = "PIN",
                    value = "1234",
                    presetId = "pin",
                    isRequired = true,
                ),
            ),
        )

        assertEquals(listOf("Recovery code"), missing)
    }

    @Test
    fun removedPresetBecomesEditableFieldWithoutLosingItsData() {
        val existing = VaultCustomField(
            id = "recovery-field",
            title = "Recovery code",
            value = "keep-this-secret",
            isProtected = true,
            sortOrder = 3,
            presetId = "removed-preset",
            fieldType = VaultCustomField.FIELD_TYPE_PASSWORD,
            placeholder = "Old hint",
            isRequired = true,
        )
        val draft = initialCustomizedDraft(
            entry = VaultEntry(
                id = "entry",
                title = "Example",
                username = "account",
                password = "secret",
                customFields = listOf(existing),
            ),
            customization = UiCustomizationPreferences(presetCustomFields = emptyList()),
        )

        val field = draft.customFields.single()
        assertEquals(existing.id, field.id)
        assertEquals(existing.title, field.title)
        assertEquals(existing.value, field.value)
        assertEquals(existing.fieldType, field.fieldType)
        assertEquals(existing.placeholder, field.placeholder)
        assertTrue(field.isProtected)
        assertEquals(null, field.presetId)
        assertFalse(field.isRequired)
        assertTrue(canDeleteCustomField(field))
        assertTrue(missingRequiredCustomFieldNames(draft.customFields).isEmpty())
    }
}
