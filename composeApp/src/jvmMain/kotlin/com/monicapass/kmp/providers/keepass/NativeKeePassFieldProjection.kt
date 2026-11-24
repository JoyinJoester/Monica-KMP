package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.models.Entry
import app.keemobile.kotpass.models.EntryValue
import app.keemobile.kotpass.models.Group

/** An operation-local projection, never retained beyond the session's guarded read.
 * Like Android NativeBrowser, history can trigger context construction but only
 * current entries are reference targets. Local placeholders work without a context.
 */
internal class NativeKeePassFieldProjection(root: Group) {
    private val context: KeePassEntryResolutionContext?

    init {
        val entries = mutableListOf<Entry>()
        fun collect(group: Group) {
            entries += group.entries
            group.groups.forEach(::collect)
        }
        collect(root)
        context = if (entries.any { containsReference(it) || it.history.any(::containsReference) }) {
            KeePassFieldReferenceResolver.buildContext(entries)
        } else null
    }

    fun value(entry: Entry, key: String): String = KeePassFieldReferenceResolver.getFieldValue(entry, key, context)

    fun fields(entry: Entry): List<NativeKeePassField> = entry.fields.map { (key, value) ->
        val raw = value.content
        NativeKeePassField(key, raw, value is EntryValue.Encrypted,
            KeePassFieldReferenceResolver.resolveValue(raw, entry, context))
    }

    private fun containsReference(entry: Entry) = entry.fields.values.any {
        it.content.contains("{REF:", ignoreCase = true)
    }
}
