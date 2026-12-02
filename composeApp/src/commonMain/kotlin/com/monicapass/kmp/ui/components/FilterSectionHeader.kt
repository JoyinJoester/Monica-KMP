package com.monicapass.kmp.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.collapse
import monica_kmp.composeapp.generated.resources.expand
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FilterSectionHeader(title: String, collapsed: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val action = stringResource(if (collapsed) Res.string.expand else Res.string.collapse)
    Row(
        modifier.clickable(interactionSource = interactions, indication = null,
            role = Role.Button, onClickLabel = action, onClick = onToggle).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        DisclosureIcon(interactions, if (collapsed) MonicaIcons.Action.expandMore else MonicaIcons.Action.expandLess)
    }
}

@Composable
internal fun DisclosureIcon(
    interactions: InteractionSource,
    image: ImageVector,
    iconModifier: Modifier = Modifier.size(20.dp),
    description: String? = null,
) {
    val focused by interactions.collectIsFocusedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val background = when {
        focused -> colors.primary
        pressed -> colors.secondaryContainer
        hovered -> colors.onSurface.copy(alpha = 0.08f)
        else -> Color.Transparent
    }
    Box(Modifier.size(28.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            image,
            contentDescription = description,
            modifier = iconModifier,
            tint = when {
                focused -> colors.onPrimary
                pressed -> colors.onSecondaryContainer
                else -> colors.onSurfaceVariant
            },
        )
    }
}
