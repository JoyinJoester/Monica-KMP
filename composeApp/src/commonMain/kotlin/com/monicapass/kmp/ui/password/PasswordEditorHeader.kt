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
    TopAppBar(
        title = {
            Text(
                stringResource(if (editing) Res.string.edit_password_title else Res.string.add_password),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
            )
        },
        navigationIcon = {
            if (!com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current) {
                IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.widthIn(max = 148.dp).defaultMinSize(minHeight = 32.dp).clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.secondaryContainer).clickable(enabled = allowLoginTypeChange, role = Role.Button) { expanded = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = typeDescription }) {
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
            IconButton(onClick = onFavoriteChange) {
                Icon(
                    if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                    stringResource(if (isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
internal fun PasswordEditorStorageCard(category: String, onCategoryChange: (String) -> Unit, categories: List<VaultCategory> = emptyList()) {
    var expanded by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val categoryLabel = if (category.isBlank() || category == "未分类") stringResource(Res.string.category_none) else category
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().clickable(interactionSource = interactions, indication = null, role = Role.Button) { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(MonicaIcons.Navigation.authenticator, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondary) }
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.storage_location), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text("Monica · $categoryLabel", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .78f))
                }
                DisclosureIcon(interactions, Icons.Default.UnfoldMore)
            }
        }
        if (expanded) {
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    TextButton(onClick = { onCategoryChange("未分类"); expanded = false }) { Text(stringResource(Res.string.category_none)) }
                    categories.sortedBy { it.sortOrder }.forEach { item ->
                        TextButton(onClick = { onCategoryChange(item.name); expanded = false }) { Text(item.name) }
                    }
                    EditorField(if (category == "未分类") "" else category, onCategoryChange, stringResource(Res.string.category))
                }
            }
        }
    }
}
