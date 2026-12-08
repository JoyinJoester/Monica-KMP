package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.LocalLoginBridge
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.io.File
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSourceSettings(binary: File) {
    val bridge = LocalLoginBridge.current ?: return
    val sources = bridge.choices()
    val clip = LocalClipboardManager.current
    var error by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (source in sources) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.pane,
                color = colors.surfaceContainerLow,
                border = desktopCardBorder(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = RoundedCornerShape(11.dp),
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(MonicaIcons.Action.folder, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(
                            source.kind + " · " + source.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { error = runCatching { bridge.enable(source, false) }.isFailure },
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(Res.string.desktop_source_read)) }
                        OutlinedButton(
                            onClick = { error = runCatching { bridge.enable(source, true) }.isFailure },
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(Res.string.desktop_source_manage)) }
                    }
                }
            }
        }
        bridge.grant?.let { grant ->
            val path = grant.file.absolutePath
            val read = !grant.manage
            val args = listOf("desktop", "--client", path, if (read) "mcp" else "sources")
            val example = if (read) buildJsonObject { putJsonObject("mcpServers") { putJsonObject("monica-desktop") {
                put("command", binary.absolutePath); put("args", JsonArray(args.map(::JsonPrimitive)))
            } } }.toString() else {
                val windows = com.sun.jna.Platform.isWindows()
                fun quote(s: String) = "'" + s.replace("'", if (windows) "''" else "'\"'\"'") + "'"
                (if (windows) "& " else "") + (listOf(binary.absolutePath) + args).joinToString(" ", transform = ::quote)
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.pane,
                color = colors.surfaceContainerLow,
                border = desktopCardBorder(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            grant.source.kind + " · " + grant.source.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ) {
                            Text(
                                stringResource(if (read) Res.string.desktop_source_read else Res.string.desktop_source_manage),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLowest,
                        border = desktopCardBorder(),
                    ) {
                        SelectionContainer {
                            Text(
                                example,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { clip.setText(AnnotatedString(example)) },
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(Res.string.copy)) }
                        TextButton(
                            onClick = bridge::close,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        ) { Text(stringResource(Res.string.desktop_source_revoke)) }
                    }
                }
            }
        }
        if (error) Text(stringResource(Res.string.desktop_access_retry), color = colors.error, style = MaterialTheme.typography.bodySmall)
    }
}
