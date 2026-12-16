package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordUrlEditor
import com.monicapass.kmp.domain.withUrlEditor
import com.monicapass.kmp.domain.PresetCustomFieldPreference
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry

internal fun initialCustomizedDraft(
    entry: VaultEntry?,
    customization: UiCustomizationPreferences,
): PasswordEntryDraft {
    val base = entry?.let(PasswordEntryDraft::fromEntry) ?: PasswordEntryDraft()
    val hasAliasMeta = base.customFields.any { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            field.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    val visibleFields = base.customFields.filterNot { field ->
        field.isInternalMonicaField() || (hasAliasMeta && field.title == "用户名")
    }.toMutableList()
    val presets = customization.presetCustomFields
        .map(PresetCustomFieldPreference::normalized)
        .filter { it.id.isNotBlank() && it.fieldName.isNotBlank() }
        .distinctBy(PresetCustomFieldPreference::id)
    val activePresetIds = presets.mapTo(mutableSetOf(), PresetCustomFieldPreference::id)
    visibleFields.indices.forEach { index ->
        val field = visibleFields[index]
        if (field.presetId != null && field.presetId !in activePresetIds) {
            visibleFields[index] = field.copy(presetId = null, isRequired = false)
        }
    }
    val matchedFieldIndexes = mutableSetOf<Int>()
    var nextSortOrder = (visibleFields.maxOfOrNull(VaultCustomField::sortOrder) ?: -1) + 1

    presets.forEach { preset ->
        val matchingIndex = visibleFields.indices.firstOrNull { index ->
            index !in matchedFieldIndexes && visibleFields[index].presetId == preset.id
        } ?: visibleFields.indices.firstOrNull { index ->
            index !in matchedFieldIndexes &&
                visibleFields[index].title.equals(preset.fieldName, ignoreCase = true)
        }
        if (matchingIndex != null) {
            matchedFieldIndexes += matchingIndex
            visibleFields[matchingIndex] = visibleFields[matchingIndex].withPresetMetadata(preset)
        } else {
            val baseId = "preset-${preset.id}"
            var fieldId = baseId
            var suffix = 2
            while (visibleFields.any { field -> field.id == fieldId }) {
                fieldId = "$baseId-${suffix++}"
            }
            visibleFields += preset.toVaultCustomField(fieldId, nextSortOrder++)
            matchedFieldIndexes += visibleFields.lastIndex
        }
    }
    val draft = base.copy(customFields = visibleFields)
    return if (entry == null) draft else draft.withUrlEditor(PasswordUrlEditor.load(entry))
}

internal fun missingRequiredCustomFieldNames(fields: List<VaultCustomField>): List<String> = fields
    .asSequence()
    .filter { field -> field.isRequired && field.value.isBlank() }
    .map { field -> field.title.ifBlank { "未命名字段" } }
    .distinctBy(String::lowercase)
    .toList()

internal fun canDeleteCustomField(field: VaultCustomField): Boolean = field.presetId == null

private fun VaultCustomField.withPresetMetadata(
    preset: PresetCustomFieldPreference,
): VaultCustomField = copy(
    title = preset.fieldName,
    isProtected = isProtected || preset.isSensitive || preset.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD,
    presetId = preset.id,
    fieldType = preset.fieldType,
    placeholder = preset.placeholder,
    isRequired = preset.isRequired,
)

private fun PresetCustomFieldPreference.toVaultCustomField(
    fieldId: String,
    sortOrder: Int,
): VaultCustomField = VaultCustomField(
    id = fieldId,
    title = fieldName,
    value = defaultValue,
    isProtected = isSensitive || fieldType == VaultCustomField.FIELD_TYPE_PASSWORD,
    sortOrder = sortOrder,
    presetId = id,
    fieldType = fieldType,
    placeholder = placeholder,
    isRequired = isRequired,
)

internal fun PasswordEntryDraft.withSeparatedUsername(
    value: String,
    preservedInternalFields: List<VaultCustomField>,
): PasswordEntryDraft {
    val fields = customFields.filterNot(VaultCustomField::isInternalMonicaField).toMutableList()
    fields += preservedInternalFields
    value.trim().takeIf(String::isNotEmpty)?.let { alias ->
        fields += VaultCustomField(
            id = "monica-username-alias",
            title = VaultCustomField.USERNAME_ALIAS_FIELD_TITLE,
            value = alias,
            sortOrder = fields.size,
        )
        fields += VaultCustomField(
            id = "monica-username-alias-meta",
            title = VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE,
            value = VaultCustomField.USERNAME_ALIAS_META_VALUE,
            sortOrder = fields.size,
        )
    }
    return copy(customFields = fields)
}

internal fun extractSeparatedUsername(entry: VaultEntry?): String {
    val fields = entry?.customFields.orEmpty()
    val hasAliasMeta = fields.any { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            field.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    return fields.firstOrNull { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && field.title == "用户名")
    }?.value.orEmpty()
}

