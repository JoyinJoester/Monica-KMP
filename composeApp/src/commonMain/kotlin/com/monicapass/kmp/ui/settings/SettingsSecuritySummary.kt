package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The Android overview starts with this summary, without a separate Settings title bar. */
@Composable
internal fun SettingsSecuritySummary(onOpen: () -> Unit, enabled: Boolean = true) {
    val allowSubtitleWrap = isDesktopUi || LocalDensity.current.fontScale > 1f
    Card(
        onClick = onOpen,
        enabled = enabled,
        modifier = if (isDesktopUi) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = if (isDesktopUi) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(Modifier.size(48.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Shield, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.security_analysis), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(Res.string.kmp_security_summary_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (allowSubtitleWrap) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(if (isDesktopUi) MonicaIcons.Navigation.forward else Icons.Default.KeyboardArrowDown, null, Modifier.size(if (isDesktopUi) 24.dp else 28.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
