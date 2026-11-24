package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.VaultCustomField
import kotlin.uuid.Uuid
import kotlin.uuid.ExperimentalUuidApi

/** Portable additions use the existing encrypted custom-field pipeline on every backend. */
@OptIn(ExperimentalUuidApi::class)
internal object EntryContentFields {
    const val ORDER = "monica.content.order"
    fun key(section: String, field: String) = "monica.content.${section.lowercase()}.$field"
    fun value(fields: List<VaultCustomField>, section: String, field: String): String =
        fields.firstOrNull { it.title == key(section, field) }?.value.orEmpty()
    fun update(fields: List<VaultCustomField>, section: String, field: String, value: String,
        protected: Boolean): List<VaultCustomField> {
        val title = key(section, field)
        val index = fields.indexOfFirst { it.title == title }
        return fields.toMutableList().apply {
            if (index >= 0) set(index, get(index).copy(value = value))
            else if (value.isNotEmpty()) add(VaultCustomField(id = Uuid.random().toString(),
                title = title, value = value, isProtected = protected))
        }
    }
    fun order(fields: List<VaultCustomField>): List<String> = fields.firstOrNull { it.title == ORDER }
        ?.value?.split(',')?.filter { it.isNotBlank() }?.distinct().orEmpty()
    fun collapseIdenticalOrderCopies(fields: List<VaultCustomField>): List<VaultCustomField> {
        val copies = fields.filter { it.title == ORDER }
        if (copies.size < 2 || copies.any { it.value != copies.first().value }) return fields
        return fields.filterNot { it.title == ORDER } + copies.first().copy(isProtected = copies.any { it.isProtected })
    }
    fun withOrder(fields: List<VaultCustomField>, sections: List<String>): List<VaultCustomField> {
        val copies = fields.filter { it.title == ORDER }
        require(copies.map { it.value }.distinct().size <= 1) { "Conflicting content order must be preserved" }
        val merged = (sections + order(fields)).distinct()
        if (merged.isEmpty()) return fields
        val existing = fields.firstOrNull { it.title == ORDER }
        val value = merged.joinToString(",")
        return fields.filterNot { it.title == ORDER } + (existing?.copy(value = value,
            isProtected = fields.any { it.title == ORDER && it.isProtected })
            ?: VaultCustomField(id = Uuid.random().toString(), title = ORDER, value = value))
    }
}
