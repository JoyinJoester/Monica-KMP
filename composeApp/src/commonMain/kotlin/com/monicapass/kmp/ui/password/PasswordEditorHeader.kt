package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.DisclosureIcon
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordEditorTopBar(
    editing: Boolean,
    loginType: String,
    onLoginTypeChange: (String) -> Unit,
    isFavorite: Boolean,
    onFavoriteChange: () -> Unit,
    onBack: () -> Unit,
    allowLoginTypeChange: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val types = listOf(
        VaultEntry.LOGIN_TYPE_PASSWORD to stringResource(Res.string.login_type_password),
        VaultEntry.LOGIN_TYPE_SSO to stringResource(Res.string.login_type_sso),
        VaultEntry.LOGIN_TYPE_WIFI to stringResource(Res.string.entry_type_wifi),
        VaultEntry.LOGIN_TYPE_SSH_KEY to stringResource(Res.string.entry_type_ssh_key),
        VaultEntry.LOGIN_TYPE_BARCODE to stringResource(Res.string.entry_type_barcode),
        "API_KEY" to stringResource(Res.string.migration_content_block_api_key),
        "GPG_KEY" to stringResource(Res.string.migration_content_block_gpg),
    )
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val barBg = if (desktop) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxWidth()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = barBg),
            title = {
                Text(
                    stringResource(if (editing) Res.string.edit_password_title else Res.string.add_password),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    fontWeight = if (desktop) FontWeight.Bold else FontWeight.Medium,
                )
            },
            navigationIcon = {
                if (!com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current) {
                    val backLabel = stringResource(Res.string.back)
                    com.monicapass.kmp.ui.desktop.DesktopTooltip(backLabel) {
                        IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, backLabel) }
                    }
                }
            },
            actions = {
                Box {
                    val typeDescription = stringResource(Res.string.login_type_label)
                    val motion = com.monicapass.kmp.ui.materialMotionEnabled()
                    val targetRotation = if (expanded) 180f else 0f
                    val animatedRotation by animateFloatAsState(targetRotation,
                        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else androidx.compose.animation.core.snap())
                    val arrowRotation = if (motion) animatedRotation else targetRotation
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.widthIn(max = 160.dp).defaultMinSize(minHeight = 34.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.secondaryContainer).clickable(enabled = allowLoginTypeChange, role = Role.Button) { expanded = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp).semantics { contentDescription = typeDescription }) {
                        Icon(if (loginType == VaultEntry.LOGIN_TYPE_PASSWORD) Icons.Default.Password else MonicaIcons.Field.key,
                            null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(types.firstOrNull { it.first == loginType }?.second ?: loginType, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f, fill = false))
                        Icon(MonicaIcons.Action.expandMore, null, Modifier.size(18.dp).rotate(arrowRotation), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    MonicaDropdownMenu(expanded, onDismissRequest = { expanded = false },
                        style = MonicaMenuStyle.CHOICE) {
                        types.forEach { (value, label) ->
                            MonicaDropdownMenuItem(
                                text = { Text(label) },
                                onClick = { onLoginTypeChange(value); expanded = false },
                                trailingIcon = if (loginType == value) {{ Icon(MonicaIcons.Action.check, null) }} else null,
                                selected = loginType == value)
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))
                val favLabel = stringResource(if (isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites)
                com.monicapass.kmp.ui.desktop.DesktopTooltip(favLabel) {
                    IconButton(onClick = onFavoriteChange) {
                        Icon(
                            if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            favLabel,
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
        if (desktop) HorizontalDivider(color = com.monicapass.kmp.ui.desktop.desktopHairlineColor())
    }
}

@Composable
internal fun PasswordEditorStorageCard(category: String, onCategoryChange: (String) -> Unit, categories: List<VaultCategory> = emptyList()) {
    var expanded by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val categoryLabel = if (category.isBlank() || category == "未分类") stringResource(Res.string.category_none) else category
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(20.dp),
            color = if (desktop) colors.surfaceContainerLow else colors.secondaryContainer,
            border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
            tonalElevation = if (desktop) 0.dp else 2.dp,
        ) {
            Row(
                Modifier.fillMaxWidth().clickable(interactionSource = interactions, indication = null, role = Role.Button) { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (desktop) colors.primaryContainer else colors.secondary,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            MonicaIcons.Navigation.authenticator,
                            null,
                            Modifier.size(20.dp),
                            tint = if (desktop) colors.onPrimaryContainer else colors.onSecondary,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.storage_location),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (desktop) colors.onSurface else colors.onSecondaryContainer,
                    )
                    Text(
                        "Monica · $categoryLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (desktop) colors.onSurfaceVariant else colors.onSecondaryContainer.copy(alpha = .78f),
                    )
                }
                DisclosureIcon(interactions, Icons.Default.UnfoldMore)
            }
        }
        if (expanded) {
            Surface(
                shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
                color = colors.surfaceContainerLow,
                border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
            ) {
                Column(Modifier.fillMaxWidth().padding(if (desktop) 16.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 0.dp)) {
                    if (desktop) {
                        val uncategorizedSelected = category.isBlank() || category == "未分类"
                        StorageCategoryRow(stringResource(Res.string.category_none), uncategorizedSelected) { onCategoryChange("未分类"); expanded = false }
                        categories.sortedBy { it.sortOrder }.forEach { item ->
                            StorageCategoryRow(item.name, category == item.name) { onCategoryChange(item.name); expanded = false }
                        }
                        Spacer(Modifier.height(4.dp))
                    } else {
                        TextButton(onClick = { onCategoryChange("未分类"); expanded = false }) { Text(stringResource(Res.string.category_none)) }
                        categories.sortedBy { it.sortOrder }.forEach { item ->
                            TextButton(onClick = { onCategoryChange(item.name); expanded = false }) { Text(item.name) }
                        }
                    }
                    EditorField(if (category == "未分类") "" else category, onCategoryChange, stringResource(Res.string.category))
                }
            }
        }
    }
}

@Composable
private fun StorageCategoryRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                MonicaIcons.Action.folder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (selected) colors.onSecondaryContainer else colors.primary,
            )
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            )
            if (selected) {
                Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onSecondaryContainer)
            }
        }
    }
}
