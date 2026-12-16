package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import okio.ByteString
import java.time.Instant

internal const val DEFAULT_LOGIN_MIME = "application/octet-stream"
internal fun BinaryReference.mimeKey() = "Monica.Attachment.v1.Mime.${hash.hex()}.$name"

// Android KeePassTransferredHistory uses native versions plus a protected millisecond remainder.
internal fun Entry.loginHistory(rows: List<VaultPasswordHistoryEntry>) = rows.asReversed().map { row ->
    val millis = row.lastUsedAtEpochMillis
    val time = Instant.ofEpochMilli(millis).let { Instant.ofEpochSecond(it.epochSecond) }
    copy(times = TimeData(time, time, time, time, null), history = emptyList(),
        fields = fields + listOf(
            "Password" to EntryValue.Encrypted(EncryptedValue.fromString(row.password)),
            TRANSFER_MILLIS to EntryValue.Encrypted(EncryptedValue.fromString(millis.toString()))))
}

// Only password-only versions can be represented by local history. Never flatten older
// attachments, plugin metadata or different usernames into a password row.
private fun Entry.passwordVersions(): List<VaultPasswordHistoryEntry>? {
    val base = copy(history = emptyList(), binaries = emptyList(), customData = emptyMap())
    return history.asReversed().map { version ->
        val password = (version.fields["Password"] as? EntryValue.Encrypted)?.content ?: return null
        if (password.isEmpty() || password.contains("{REF:", true)) return null
        val time = version.times?.lastModificationTime ?: return null
        val marker = version.fields[TRANSFER_MILLIS]
        val millis = if (marker == null) time.toEpochMilli() else {
            val value = (marker as? EntryValue.Encrypted)?.content?.toLongOrNull() ?: return null
            if (Instant.ofEpochMilli(value).epochSecond != time.epochSecond) return null
            value
        }
        val normalized = version.copy(times = base.times, fields = EntryFields(
            (version.fields.toMap() - TRANSFER_MILLIS) + ("Password" to (base.fields["Password"] ?: return null))))
        if (!NativeKeePassHistoryPolicy.equivalent(base, normalized)) return null
        VaultPasswordHistoryEntry("", password, millis)
    }
}

internal fun Entry.loginAssets(pool: Map<ByteString, BinaryData>): KeePassLoginAssets {
    val files = if (binaries.size > 128 || binaries.distinctBy { it.name }.size != binaries.size) null else binaries.map { ref ->
        val binary = checkNotNull(pool[ref.hash])
        val size = if (binary is BinaryData.Uncompressed) binary.rawContent.size else {
            val data = binary.inputStream().use { it.readLimited(MAX_NATIVE_BYTES) }
            try { data.size } finally { data.fill(0) }
        }
        VaultAttachment(ref.name, VaultAttachment.SOURCE_KEEPASS, ref.name, customData[ref.mimeKey()]?.value ?: DEFAULT_LOGIN_MIME,
            size.toLong(), keepassBinaryRef = ref.hash.hex(), createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
    }.takeIf { files -> files.all { it.sizeBytes in 1..MAX_ATTACHMENT_BYTES.toLong() && it.fileName.isNotBlank() } }
    val mimeKeys = binaries.mapTo(hashSetOf()) { it.mimeKey() }
    return KeePassLoginAssets(files, passwordVersions(), customData.keys.any { it !in mimeKeys })
}
