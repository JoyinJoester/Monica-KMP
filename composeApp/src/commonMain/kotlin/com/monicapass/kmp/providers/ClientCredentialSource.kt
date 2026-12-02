package com.monicapass.kmp.providers

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Public picker metadata only. Values are resolved after explicit field selection. */
internal data class ClientCredentialEntry(val id: String,val title: String)
internal data class ClientCredentialField(val id: String,val label: String)
internal class ClientCredentialSource(val id: String,val name: String,val current: () -> Boolean,
    private val loadEntries: suspend () -> List<ClientCredentialEntry>,
    private val loadFields: suspend (String) -> List<ClientCredentialField>,
    private val readField: suspend (String,String) -> String) {
    suspend fun entries(): List<ClientCredentialEntry> { check(current()); return loadEntries().also { currentCoroutineContext().ensureActive(); check(current()) } }
    suspend fun fields(entry: String): List<ClientCredentialField> { check(current()); return loadFields(entry).also { currentCoroutineContext().ensureActive(); check(current()) } }
    suspend fun resolve(entry: String,field: String): String {
        check(current()); val value=readField(entry,field); currentCoroutineContext().ensureActive(); check(current())
        require(value.length in 16..4096 && value.all { it.code in 33..126 }); return value
    }
    override fun toString()="ClientCredentialSource(<redacted>)"
}
