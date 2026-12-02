package com.monicapass.kmp.ui.desktop

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.settings.destinationLabel
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class WorkspaceLocation(val vault: String, val segments: List<String>) {
    val path: String get() = (listOf(vault) + segments).joinToString(" › ")
}

internal data class EditorLocation(val owner: Any, val location: WorkspaceLocation)
internal val LocalEditorLocation = staticCompositionLocalOf<MutableState<EditorLocation?>?> { null }

/** Only presentation strings are published; disposing the editor releases the override. */
@Composable
internal fun PasswordEditorLocation(category: String, editing: Boolean) {
    val holder = LocalEditorLocation.current ?: return
    val owner = remember { Any() }
    val location = WorkspaceLocation(stringResource(Res.string.category_selection_menu_local_database), listOf(
        destinationLabel(VaultDestination.PASSWORDS),
        if (category.isBlank() || category == "未分类") stringResource(Res.string.category_none) else category,
        stringResource(if (editing) Res.string.edit_password_title else Res.string.add_password),
    ))
    SideEffect { holder.value = EditorLocation(owner, location) }
    DisposableEffect(holder, owner) {
        onDispose { if (holder.value?.owner === owner) holder.value = null }
    }
}

@Composable
internal fun workspaceLocation(app: VaultAppState, vault: String): WorkspaceLocation {
    val providers = app.providers
    if (providers.visible) {
        val segments = when {
            providers.cloud.visible -> emptyList()
            providers.mdbx.visible -> listOfNotNull(providers.mdbx.folder?.title, providers.mdbx.detail?.item?.title)
            providers.page == ProviderPage.KEEPASS -> {
                val groups = providers.keepassWorkspace?.groups.orEmpty().associateBy { it.id }
                val visited = mutableSetOf<String>()
                val path = mutableListOf<String>()
                var id = providers.keepassDetail?.entry?.groupId ?: providers.selectedGroup
                while (id != null && visited.add(id)) {
                    val group = groups[id] ?: break
                    if (group.parentId != null) path.add(0, group.name)
                    id = group.parentId
                }
                path + listOfNotNull(providers.keepassDetail?.entry?.title)
            }
            providers.page == ProviderPage.BITWARDEN -> listOfNotNull(providers.bitwardenDetail?.name)
            else -> emptyList()
        }
        return WorkspaceLocation(vault, segments)
    }
    val selected = app.selectedEntry.takeIf { app.currentDestination == VaultDestination.PASSWORDS }
    val secondary = app.secureItems.firstOrNull {
        it.id == (app.secondaryEditorItemId ?: app.secondaryDetailItemId ?: app.passkeyDetailItemId)
    }
    val localEditor = app.isAddDialogOpen || app.isSecondaryEditorOpen
    val folder = when {
        selected != null -> selected.category
        app.isSecondaryEditorOpen -> null
        secondary != null -> app.categoryRecords.firstOrNull { it.id == secondary.categoryId }?.name
        app.currentDestination == VaultDestination.VAULT_V2 -> app.categoryRecords.firstOrNull { it.id == app.vaultV2Preferences.categoryId }?.name
        app.currentDestination == VaultDestination.PASSWORDS -> app.passwordFolderFilter?.name ?: app.selectedCategory
        else -> null
    }
    val normalizedFolder = folder?.let { if (it.isBlank() || it == "未分类") stringResource(Res.string.category_none) else it }
    val action = when {
        app.isSecondaryEditorOpen -> stringResource(if (app.secondaryEditorItemId == null) Res.string.add else Res.string.edit)
        app.isAddDialogOpen -> stringResource(Res.string.add_password)
        else -> null
    }
    return WorkspaceLocation(if (localEditor) stringResource(Res.string.category_selection_menu_local_database) else vault,
        listOfNotNull(destinationLabel(app.currentDestination), normalizedFolder, selected?.title ?: secondary?.title, action))
}
