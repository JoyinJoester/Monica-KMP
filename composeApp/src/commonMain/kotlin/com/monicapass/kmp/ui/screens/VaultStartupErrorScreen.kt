package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A failed storage check must never masquerade as a new empty vault. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VaultStartupErrorScreen(onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        val content: @Composable () -> Unit = {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(if (desktop) 32.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = if (desktop) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(20.dp),
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(28.dp))
                    }
                }
                Text(
                    stringResource(Res.string.local_startup_failed),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = colors.onSurface,
                )
                Button(
                    onClick = onRetry,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(Res.string.local_retry))
                }
            }
        }
        if (desktop) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = colors.surfaceContainerLow,
                border = desktopCardBorder(),
                shadowElevation = 2.dp,
            ) { content() }
        } else {
            content()
        }
    }
}
