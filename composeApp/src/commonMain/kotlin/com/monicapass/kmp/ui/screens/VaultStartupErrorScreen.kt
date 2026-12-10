package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    val ambientBackdrop = if (desktop) {
        Modifier.drawBehind {
            val radius = maxOf(size.width, size.height) * 0.62f
            if (radius > 0f) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.errorContainer.copy(alpha = 0.24f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.28f),
                        radius = radius,
                    ),
                )
            }
        }
    } else Modifier
    Box(Modifier.fillMaxSize().then(ambientBackdrop).padding(24.dp), contentAlignment = Alignment.Center) {
        val content: @Composable () -> Unit = {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(if (desktop) 36.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (desktop) {
                        Surface(
                            modifier = Modifier.size(96.dp),
                            shape = CircleShape,
                            color = colors.errorContainer.copy(alpha = 0.28f),
                        ) {}
                    }
                    Surface(
                        modifier = Modifier.size(if (desktop) 72.dp else 64.dp),
                        shape = if (desktop) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(20.dp),
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(30.dp))
                        }
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(Res.string.app_name),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.error,
                    )
                    Text(
                        stringResource(Res.string.local_startup_failed),
                        style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onRetry,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                ) {
                    Icon(MonicaIcons.Action.refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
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
