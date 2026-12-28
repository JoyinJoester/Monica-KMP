package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.mdbx.MdbxApiTokenPayload
import com.monicapass.kmp.vault.ImportTarget
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.util.Base64

internal data class TokenSummary(val index: Int, val title: String, val provider: String, val attachments: Int)
internal class TokenReview(val target: ImportTarget, val rows: List<TokenSummary>, val skipped: Int)

@Serializable
private class TokenFile(val fileName: String, val mimeType: String, val size: Long, val sha256: String, val contentBase64: String)

@Serializable
private class AndroidToken(val title: String, val payload: String, val metadata: String, val favorite: Boolean = false,
    val attachments: List<TokenFile> = emptyList(), val attachmentCount: Int = 0) {
    fun summary(index: Int): TokenSummary {
        require(MdbxApiTokenPayload.isValidStorageName(title) && MdbxApiTokenPayload.isValidForStorage(payload))
        val data = checkNotNull(MdbxApiTokenPayload.decode(payload))
        val provider = MdbxApiTokenPayload.text(data, "provider")
        val secret = MdbxApiTokenPayload.text(data, "token")
        require(!title.contains(secret) && !provider.contains(secret) && attachmentCount == attachments.size)
        require(attachments.all { it.fileName.isNotBlank() && it.fileName.none { c -> c.isISOControl() || c == '/' || c == '\\' } &&
            it.size in 0..32L * 1024 * 1024 && it.sha256.matches(Regex("[0-9a-fA-F]{64}")) &&
            it.contentBase64.length.toLong() <= ((it.size + 2) / 3) * 4 })
        return TokenSummary(index, title, provider, attachments.size)
    }

    fun project(id: String, now: Long): PortableVaultData {
        val data = checkNotNull(MdbxApiTokenPayload.decode(payload))
        val block = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_TOKEN).edited(title, mapOf(
            "provider" to MdbxApiTokenPayload.text(data, "provider"), "api_base" to MdbxApiTokenPayload.text(data, "api_base"),
            "token" to MdbxApiTokenPayload.text(data, "token"), "notes" to MdbxApiTokenPayload.text(data, "note")))
        val files = attachments.mapIndexed { index, file ->
            VaultAttachment("$id-$index", VaultAttachment.SOURCE_LOCAL, file.fileName, file.mimeType, file.size,
                sha256Hex = file.sha256, createdAtEpochMillis = now, updatedAtEpochMillis = now)
        }
        val row = VaultEntry(id, title, "", "", isFavorite = favorite, createdAtEpochMillis = now, updatedAtEpochMillis = now,
            customFields = PasswordContentBlocks.put(emptyList(), block), attachments = files)
        return PortableVaultData(exportedAtEpochMillis = now, entries = listOf(row),
            attachmentPayloads = files.zip(attachments).associate { (file, source) -> file.id to source.contentBase64 })
    }
}

internal class AndroidTokenArchive(encoded: String?, entries: List<VaultEntry>) {
    private val rows = if (encoded == null) JsonArray(emptyList()) else {
        val bytes = Base64.getDecoder().decode(encoded)
        try { Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonArray }
        finally { bytes.fill(0) }
    }
    private val existing = entries.flatMap { PasswordContentBlocks.read(it.customFields) }.mapNotNull { stored ->
        stored.block?.takeIf { it.kind == PasswordContentBlocks.Kind.API_TOKEN }?.value("token")
    }.toSet()

    private fun read(index: Int): AndroidToken {
        val token = Json.decodeFromJsonElement<AndroidToken>(rows[index])
        val data = checkNotNull(MdbxApiTokenPayload.decode(token.payload))
        require(MdbxApiTokenPayload.text(data, "token") !in existing)
        return token
    }
    fun review(target: ImportTarget): TokenReview {
        val valid = rows.indices.mapNotNull { index -> runCatching { read(index).summary(index) }.getOrNull() }
        return TokenReview(target, valid, rows.size - valid.size)
    }
    fun project(row: TokenSummary, id: String, now: Long): PortableVaultData {
        val token = read(row.index)
        require(token.summary(row.index) == row)
        return token.project(id, now)
    }
}

@Composable
internal fun AndroidTokenDialog(state: VaultAppState, dismiss: () -> Unit) {
    var review by remember { mutableStateOf<TokenReview?>(null) }
    var selected by remember { mutableStateOf<TokenSummary?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        try { review = state.reviewAndroidTokens() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val current = review
    val row = selected
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(Res.string.mdbx_token_collection)) }, text = {
        when {
            failed -> Text(stringResource(Res.string.import_data_error))
            current == null -> LinearProgressIndicator()
            row != null -> Column {
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                Text(row.provider)
                Text(stringResource(Res.string.attachment_section_title) + " · " + row.attachments)
            }
            else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                if (current.rows.isEmpty()) item { Text(stringResource(Res.string.no_results)) }
                items(current.rows) { value ->
                    TextButton(onClick = { selected = value }) { Text(value.title + " · " + value.provider) }
                }
                if (current.skipped > 0) item { Text(stringResource(Res.string.import_skipped_rows) + " · " + current.skipped) }
            }
        }
    }, confirmButton = {
        if (row != null && current != null) Button(enabled = !state.editorSaveBusy, onClick = {
            state.importAndroidToken(current, row)
            dismiss()
        }) { Text(stringResource(Res.string.import_data)) }
    }, dismissButton = {
        TextButton(onClick = { if (row == null) dismiss() else selected = null }) { Text(stringResource(Res.string.cancel)) }
    })
}
