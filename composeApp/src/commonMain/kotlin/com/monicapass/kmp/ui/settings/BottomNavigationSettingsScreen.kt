package com.monicapass.kmp.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.*

/** Original BottomNavSettingsScreen: draggable cards, independent visibility and single-tab hiding. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BottomNavigationSettingsScreen(state: VaultAppState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val dragInteractions = remember { MutableInteractionSource() }
    var localOrder by remember { mutableStateOf(state.navigationDestinationOrder) }
    var dragging by remember { mutableStateOf(false) }
    var invalidatedDrag by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val resumed = LocalAppResumed.current
    val currentResumed by rememberUpdatedState(resumed)
    val moveUp = stringResource(Res.string.bottom_nav_move_up)
    val moveDown = stringResource(Res.string.bottom_nav_move_down)
    val saveFailed = stringResource(Res.string.save_failed)
    fun restore() { localOrder = state.navigationDestinationOrder }
    fun persist(order: List<VaultDestination>, shown: List<VaultDestination>, autoHide: Boolean = state.autoHideBottomNavWhenSingleTab) {
        if (saving || !state.isUnlocked) { restore(); return }
        saving = true
        error = null
        scope.launch {
            try {
                if (!state.applyNavigationSettings(order, shown, autoHide)) error = state.operationError ?: saveFailed
            } finally { restore(); saving = false }
        }
    }
    fun back() { if (!saving) { invalidatedDrag = true; restore(); onBack() } }
    PlatformBackHandler(true, ::back)
    LaunchedEffect(state.navigationDestinationOrder) { if (!dragging && !saving) restore() }
    LaunchedEffect(resumed) { if (!resumed) { invalidatedDrag = true; restore() } }
    LaunchedEffect(dragInteractions) {
        dragInteractions.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> Unit
                is DragInteraction.Cancel -> { invalidatedDrag = true; dragging = false; restore() }
                is DragInteraction.Stop -> {
                    dragging = false
                    if (!invalidatedDrag && currentResumed && localOrder != state.navigationDestinationOrder) persist(localOrder, state.visibleDestinations)
                    else restore()
                }
                else -> Unit
            }
        }
    }
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        if (!saving && !invalidatedDrag && from.key is String && to.key is String) {
            val fromIndex = localOrder.indexOfFirst { it.name == from.key }
            val toIndex = localOrder.indexOfFirst { it.name == to.key }
            if (fromIndex >= 0 && toIndex >= 0) localOrder = localOrder.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }
    val desktop = isDesktopUi
    val bg = MaterialTheme.colorScheme.surface
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = bg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (desktop) {
                DesktopSettingsDetailTopBar(
                    title = stringResource(Res.string.dock_edit),
                    busy = saving,
                    onBack = ::back,
                    showBack = true,
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = bg),
                    title = {
                        Text(
                            stringResource(Res.string.bottom_nav_settings),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = ::back, enabled = !saving) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxSize()) {
            Text(stringResource(if (desktop) Res.string.qs_dock_subtitle else Res.string.bottom_nav_reorder_hint), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = if (desktop) 24.dp else 20.dp, vertical = 14.dp))
            if (saving && !desktop) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth().testTag("navigation_settings_list"),
                userScrollEnabled = !reorder.isAnyItemDragging,
                contentPadding = PaddingValues(horizontal = if (desktop) 24.dp else 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(localOrder, key = { it.name }) { destination ->
                    ReorderableItem(reorder, key = destination.name, enabled = !saving) { isDragging ->
                        val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp,
                            animationSpec = if (state.reduceAnimations) snap() else spring(), label = "bottom_nav_drag_elevation")
                        val checked = destination in state.visibleDestinations
                        val canToggle = !saving && !dragging && (!checked || state.visibleDestinations.count { it != VaultDestination.SETTINGS } > 1)
                        val index = localOrder.indexOf(destination)
                        BottomNavigationConfigRow(icon = navigationSettingsIcon(destination), title = destinationLabel(destination),
                            subtitle = stringResource(Res.string.bottom_nav_toggle_subtitle), checked = checked, switchEnabled = canToggle,
                            onCheckedChange = { shown ->
                                persist(localOrder, if (shown) state.visibleDestinations + destination else state.visibleDestinations - destination)
                            }, dragHandleModifier = Modifier.testTag("navigation_drag_${destination.name}").run {
                                val start: (androidx.compose.ui.geometry.Offset) -> Unit = { invalidatedDrag = false; dragging = true; error = null }
                                if (desktop) draggableHandle(enabled = !saving, interactionSource = dragInteractions, onDragStarted = start)
                                else longPressDraggableHandle(enabled = !saving, interactionSource = dragInteractions, onDragStarted = start)
                            }
                                .semantics {
                                    customActions = buildList {
                                        if (index > 0 && !saving) add(CustomAccessibilityAction(moveUp) {
                                            val next = localOrder.toMutableList().apply { add(index - 1, removeAt(index)) }
                                            localOrder = next; persist(next, state.visibleDestinations); true
                                        })
                                        if (index < localOrder.lastIndex && !saving) add(CustomAccessibilityAction(moveDown) {
                                            val next = localOrder.toMutableList().apply { add(index + 1, removeAt(index)) }
                                            localOrder = next; persist(next, state.visibleDestinations); true
                                        })
                                    }
                                }, modifier = Modifier.shadow(elevation).testTag("navigation_row_${destination.name}"),
                            switchModifier = Modifier.testTag("navigation_switch_${destination.name}"))
                    }
                }
                item("auto_hide_single_tab") {
                    BottomNavigationConfigRow(Icons.Default.VisibilityOff, stringResource(Res.string.bottom_nav_auto_hide_single_tab_title),
                        stringResource(Res.string.bottom_nav_auto_hide_single_tab_subtitle), state.autoHideBottomNavWhenSingleTab,
                        !saving && !dragging, { persist(localOrder, state.visibleDestinations, it) }, showDragHandle = false,
                        switchModifier = Modifier.testTag("navigation_auto_hide"))
                }
            }
        }
        if (desktop) {
            DesktopListScrollbar(
                state = list,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }
        }
    }
}

@Composable
internal fun BottomNavigationConfigRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean,
    switchEnabled: Boolean, onCheckedChange: (Boolean) -> Unit, showDragHandle: Boolean = true,
    dragHandleModifier: Modifier = Modifier, modifier: Modifier = Modifier, switchModifier: Modifier = Modifier) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().then(modifier),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceVariant.copy(alpha = .35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (desktop) 6.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                color = if (checked) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                if (!desktop || !showDragHandle) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (showDragHandle) {
                Box(Modifier.size(36.dp).then(dragHandleModifier), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.DragIndicator, null, tint = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
            }
            Switch(checked, onCheckedChange, enabled = switchEnabled, modifier = switchModifier)
        }
    }
}

private fun navigationSettingsIcon(destination: VaultDestination): ImageVector = when (destination) {
    VaultDestination.AUTHENTICATOR -> Icons.Default.Security
    VaultDestination.WALLET -> Icons.Default.Wallet
    VaultDestination.NOTES -> Icons.Default.Note
    VaultDestination.STEAM -> com.monicapass.kmp.ui.navigation.SteamDockIcon
    else -> settingsDestinationIcon(destination)
}
