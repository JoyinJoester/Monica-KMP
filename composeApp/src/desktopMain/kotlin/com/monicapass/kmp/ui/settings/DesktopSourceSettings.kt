package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.monicapass.kmp.platform.LocalLoginBridge
import java.io.File
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopSourceSettings(binary: File) {
    val bridge = LocalLoginBridge.current ?: return
    val sources = bridge.choices()
    val clip = LocalClipboardManager.current
    var error by remember { mutableStateOf(false) }
    for (source in sources) {
        Text(source.kind + " · " + source.name, style = MaterialTheme.typography.titleSmall)
        Row {
            TextButton(onClick = { error = runCatching { bridge.enable(source,false) }.isFailure }) { Text(stringResource(Res.string.desktop_source_read)) }
            TextButton(onClick = { error = runCatching { bridge.enable(source,true) }.isFailure }) { Text(stringResource(Res.string.desktop_source_manage)) }
        }
    }
    bridge.grant?.let { grant ->
        val path = grant.file.absolutePath
        val read = !grant.manage
        val args = listOf("desktop","--client",path,if (read) "mcp" else "sources")
        val example = if (read) buildJsonObject { putJsonObject("mcpServers") { putJsonObject("monica-desktop") {
            put("command",binary.absolutePath); put("args",JsonArray(args.map(::JsonPrimitive)))
        } } }.toString() else {
            val windows = com.sun.jna.Platform.isWindows()
            fun quote(s: String) = "'" + s.replace("'",if (windows) "''" else "'\"'\"'") + "'"
            (if (windows) "& " else "") + (listOf(binary.absolutePath) + args).joinToString(" ",transform=::quote)
        }
        Text(grant.source.kind + " · " + grant.source.name + " · " + stringResource(if (read) Res.string.desktop_source_read else Res.string.desktop_source_manage))
        SelectionContainer { Text(example,style=MaterialTheme.typography.bodySmall) }
        Row {
            TextButton(onClick = { clip.setText(AnnotatedString(example)) }) { Text(stringResource(Res.string.copy)) }
            TextButton(onClick = bridge::close) { Text(stringResource(Res.string.desktop_source_revoke)) }
        }
    }
    if (error) Text(stringResource(Res.string.desktop_access_retry),color=MaterialTheme.colorScheme.error)
}
