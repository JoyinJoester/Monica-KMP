package com.monicapass.kmp.providers.keepass

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.exchange.SteamMaFilePayload

/** Android SteamExternalMaFileContract: explicit marker and a single independent maFile. */
object KeePassSteamPayload {
    const val MARKER_FIELD = "Monica.Type"
    const val MARKER_VALUE = "steam_mafile_v1"
    const val MAX_BYTES = 1024 * 1024

    fun attachmentName(detail: NativeKeePassEntryDetail): String {
        require(!detail.entry.recycled)
        val markers = detail.fields.filter { it.name.trim().equals(MARKER_FIELD, ignoreCase = true) }
        require(markers.size == 1 && markers.single().value.trim().equals(MARKER_VALUE, ignoreCase = true))
        return detail.attachments.filter { it.name.trim().endsWith(".mafile", ignoreCase = true) }.single().name
    }
    fun isReadable(detail: NativeKeePassEntryDetail): Boolean = runCatching { attachmentName(detail) }.isSuccess

    fun fileName(payload: SteamMaFilePayload): String {
        val base = payload.accountName.ifBlank { payload.steamId }.ifBlank { "steam" }
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim().take(80).ifBlank { "steam" }
        return "$base.maFile"
    }
    fun patch(payload: SteamMaFilePayload) = NativeKeePassEntryPatch(listOf(
        NativeKeePassField("Title", payload.displayName.ifBlank { payload.accountName }.ifBlank { payload.steamId }.ifBlank { "Steam" }, false),
        NativeKeePassField("UserName", payload.accountName, false),
        NativeKeePassField("URL", "https://steamcommunity.com", false),
        NativeKeePassField("Password", "", true),
        NativeKeePassField(MARKER_FIELD, MARKER_VALUE, false),
    ))
    fun decode(read: NativeKeePassAttachmentRead): SteamMaFilePayload {
        val name = attachmentName(read.detail)
        require(read.bytes.size in 1..MAX_BYTES)
        val payload = SteamMaFileParser.parse(read.bytes, name)
        return payload.copy(displayName = read.detail.entry.title.ifBlank { payload.displayName })
    }
}
