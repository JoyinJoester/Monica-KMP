package com.monicapass.kmp.domain

interface VaultRepository {
    fun getAll(): List<VaultEntry>

    fun upsert(entry: VaultEntry)

    fun delete(id: String)
}

class InMemoryVaultRepository(
    initialEntries: List<VaultEntry> = emptyList(),
) : VaultRepository {
    private val entries = initialEntries.associateByTo(linkedMapOf(), VaultEntry::id)

    override fun getAll(): List<VaultEntry> = entries.values.toList()

    override fun upsert(entry: VaultEntry) {
        entries[entry.id] = entry
    }

    override fun delete(id: String) {
        entries.remove(id)
    }
}
