package com.monicapass.kmp.ui.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.presentation.LoginFormat
import com.monicapass.kmp.presentation.LoginTransferState
import com.monicapass.kmp.presentation.TransferResult
import com.monicapass.kmp.presentation.TransferReview
import com.monicapass.kmp.presentation.TransferRole
import com.monicapass.kmp.presentation.TransferRow
import com.monicapass.kmp.presentation.TransferSheet
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoginTransferDialog(state: LoginTransferState, busy: Boolean) {
    val sheet = state.sheet ?: return
    val desktop = isDesktopUi
    if (desktop) TrackDesktopModal()

    val endpointKey = remember(sheet.nativeName, sheet.direct, sheet.peerIndex, sheet.peerName, sheet.peers) {
        listOf(sheet.nativeName, sheet.direct, sheet.peerIndex, sheet.peerName, sheet.peers)
    }
    var selectedIds by remember(sheet.outbound, endpointKey) { mutableStateOf(emptySet<String>()) }
    var move by remember(sheet.outbound, endpointKey, sheet.canMove) { mutableStateOf(false) }
    var keepBoth by remember(sheet.outbound, endpointKey) { mutableStateOf(false) }
    val effectiveMove = move && sheet.canMove

    val rowIds = remember(sheet.rows) { sheet.rows.mapTo(HashSet()) { it.id } }
    val activeSelected = remember(selectedIds, rowIds) {
        selectedIds.filterTo(LinkedHashSet()) { it in rowIds }
    }

    val result = sheet.result
    val review = if (result == null) sheet.review else null
    var acknowledged by remember(review) { mutableStateOf(false) }

    val stageIndex = when {
        result != null -> 2
        review != null -> 1
        else -> 0
    }
    var previousStage by remember { mutableIntStateOf(stageIndex) }
    val stageDirection = when {
        stageIndex > previousStage -> 1
        stageIndex < previousStage -> -1
        else -> 0
    }
    SideEffect { previousStage = stageIndex }

    val canRunCurrentDirection = if (sheet.outbound) sheet.canImport else sheet.canExport
    val canSwitchDirection = if (sheet.outbound) sheet.canExport else sheet.canImport
    val reviewLossEntries = remember(review) {
        review?.losses?.entries?.filter { it.value > 0 }.orEmpty()
    }
    val reviewRetainedEntries = remember(review) {
        review?.retained?.entries?.filter { it.value > 0 }.orEmpty()
    }
    val reviewHasLosses = reviewLossEntries.isNotEmpty()
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = { if (!busy) state.dismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !busy,
            dismissOnClickOutside = !busy,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .heightIn(max = 740.dp)
                .then(rememberDesktopEntrance("migration-dialog", modal = true))
                .testTag("migration-dialog"),
            shape = DesktopExpressive.dialog,
            color = colors.surfaceContainerHigh,
            tonalElevation = if (desktop) 0.dp else 6.dp,
            shadowElevation = if (desktop) 8.dp else 12.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                TransferDialogHeader(
                    sheet = sheet,
                    review = review,
                    result = result,
                    reviewHasLosses = reviewHasLosses,
                    selectedCount = activeSelected.size,
                    busy = busy,
                    onDismiss = state::dismiss,
                )
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .then(rememberDesktopEntrance(stageIndex, direction = stageDirection)),
                ) {
                    when {
                        result != null -> TransferResultBody(
                            sheet = sheet,
                            result = result,
                            desktop = desktop,
                        )
                        review != null -> TransferReviewBody(
                            sheet = sheet,
                            review = review,
                            lossEntries = reviewLossEntries,
                            retainedEntries = reviewRetainedEntries,
                            acknowledged = acknowledged,
                            onAcknowledgedChange = { acknowledged = it },
                            busy = busy,
                            desktop = desktop,
                        )
                        else -> TransferSelectionBody(
                            sheet = sheet,
                            selectedIds = activeSelected,
                            move = effectiveMove,
                            keepBoth = keepBoth,
                            canSwitchDirection = canSwitchDirection,
                            busy = busy,
                            desktop = desktop,
                            onDirectChange = { direct ->
                                if (direct != sheet.direct) {
                                    selectedIds = emptySet()
                                    move = false
                                    keepBoth = false
                                    state.selectDirect(direct)
                                }
                            },
                            onSelectPeer = { index ->
                                if (!sheet.direct || sheet.peerIndex != index) {
                                    selectedIds = emptySet()
                                    move = false
                                    keepBoth = false
                                    state.selectPeer(index)
                                }
                            },
                            onSwitchDirection = {
                                selectedIds = emptySet()
                                move = false
                                keepBoth = false
                                state.switchDirection(!sheet.outbound)
                            },
                            onMoveChange = { move = it && sheet.canMove },
                            onKeepBothChange = { keepBoth = it },
                            onToggleAll = {
                                val allSelected = sheet.rows.isNotEmpty() && activeSelected.size == sheet.rows.size
                                selectedIds = if (allSelected) emptySet()
                                else sheet.rows.mapTo(LinkedHashSet()) { it.id }
                            },
                            onToggleRow = { id, checked ->
                                selectedIds = if (checked) activeSelected + id else activeSelected - id
                            },
                        )
                    }
                }
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
                TransferDialogFooter(
                    review = review,
                    result = result,
                    reviewHasLosses = reviewHasLosses,
                    acknowledged = acknowledged,
                    canReview = !busy && activeSelected.isNotEmpty() && canRunCurrentDirection,
                    busy = busy,
                    onDismiss = state::dismiss,
                    onBack = state::back,
                    onReview = { state.review(activeSelected, effectiveMove, keepBoth) },
                    onConfirm = {
                        if (review != null) state.confirm(review, acknowledged)
                    },
                )
            }
        }
    }
}

@Composable
private fun TransferDialogHeader(
    sheet: TransferSheet,
    review: TransferReview?,
    result: TransferResult?,
    reviewHasLosses: Boolean,
    selectedCount: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (badgeIcon, badgeContainer, badgeContent) = when {
        result != null && result.failed -> Triple(
            Icons.Default.ErrorOutline,
            colors.errorContainer,
            colors.onErrorContainer,
        )
        result != null && result.unverified > 0 -> Triple(
            MonicaIcons.Field.warning,
            colors.tertiaryContainer,
            colors.onTertiaryContainer,
        )
        result != null -> Triple(
            Icons.Default.CheckCircle,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )
        review != null && reviewHasLosses -> Triple(
            MonicaIcons.Field.warning,
            if (review.move) colors.errorContainer else colors.tertiaryContainer,
            if (review.move) colors.onErrorContainer else colors.onTertiaryContainer,
        )
        review != null -> Triple(
            MonicaIcons.Action.checklist,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )
        else -> Triple(
            MonicaIcons.Action.sync,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )
    }

    val subtitle = when {
        result != null && !result.failed && result.unverified > 0 ->
            "${stringResource(Res.string.migration_verified)} · ${result.verified} · ${stringResource(Res.string.migration_uncertain)} · ${result.unverified}"
        result != null && !result.failed -> "${stringResource(Res.string.migration_verified)} · ${result.verified}"
        result != null -> null
        review != null -> "${stringResource(Res.string.migration_review)} · ${stringResource(if (review.move) Res.string.move else Res.string.copy)}"
        sheet.rows.isNotEmpty() -> "${stringResource(Res.string.bitwarden_selected)} · $selectedCount / ${sheet.rows.size}"
        else -> null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = RoundedCornerShape(14.dp),
            color = badgeContainer,
            contentColor = badgeContent,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(badgeIcon, contentDescription = null, modifier = Modifier.size(21.dp))
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(Res.string.migration_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (busy) {
            MonicaLoadingIndicator(modifier = Modifier.size(22.dp))
        }
        if (review != null) {
            IconButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.testTag("migration-close"),
            ) {
                Icon(
                    MonicaIcons.Action.clear,
                    contentDescription = stringResource(Res.string.close),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferSelectionBody(
    sheet: TransferSheet,
    selectedIds: Set<String>,
    move: Boolean,
    keepBoth: Boolean,
    canSwitchDirection: Boolean,
    busy: Boolean,
    desktop: Boolean,
    onDirectChange: (Boolean) -> Unit,
    onSelectPeer: (Int) -> Unit,
    onSwitchDirection: () -> Unit,
    onMoveChange: (Boolean) -> Unit,
    onKeepBothChange: (Boolean) -> Unit,
    onToggleAll: () -> Unit,
    onToggleRow: (String, Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val allSelected = sheet.rows.isNotEmpty() && selectedIds.size == sheet.rows.size
    val hasMultiPeers = sheet.peers.size > 1
    val hasSinglePeer = sheet.peers.size == 1 || (sheet.peers.isEmpty() && sheet.peerName != null)

    Box(Modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = if (desktop) 28.dp else 24.dp,
                top = 14.dp,
                bottom = 14.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasSinglePeer || hasMultiPeers) item(key = "peer") {
                TransferEndpointCard(
                    sheet = sheet,
                    multiPeers = hasMultiPeers,
                    busy = busy,
                    desktop = desktop,
                    onDirectChange = onDirectChange,
                    onSelectPeer = onSelectPeer,
                )
            }
            item(key = "route") {
                TransferRouteCard(
                    sheet = sheet,
                    canSwitch = canSwitchDirection,
                    busy = busy,
                    onSwitch = onSwitchDirection,
                )
            }
            item(key = "options") {
                TransferOptionsCard(
                    canMove = sheet.canMove,
                    move = move,
                    keepBoth = keepBoth,
                    busy = busy,
                    desktop = desktop,
                    onMoveChange = onMoveChange,
                    onKeepBothChange = onKeepBothChange,
                )
            }
            item(key = "list-header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${stringResource(Res.string.bitwarden_selected)} · ${selectedIds.size} / ${sheet.rows.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = allSelected,
                        onClick = onToggleAll,
                        enabled = !busy && sheet.rows.isNotEmpty(),
                        modifier = Modifier.testTag("migration-all"),
                        shape = RoundedCornerShape(
                            if (allSelected) DesktopExpressive.chipRadiusSelected
                            else DesktopExpressive.chipRadiusIdle,
                        ),
                        leadingIcon = if (allSelected) {
                            {
                                Icon(
                                    MonicaIcons.Action.check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = colors.surfaceContainerLow,
                            labelColor = colors.onSurfaceVariant,
                            selectedContainerColor = colors.secondaryContainer,
                            selectedLabelColor = colors.onSecondaryContainer,
                            selectedLeadingIconColor = colors.primary,
                        ),
                        border = if (desktop) null else FilterChipDefaults.filterChipBorder(
                            enabled = !busy && sheet.rows.isNotEmpty(),
                            selected = allSelected,
                        ),
                        label = {
                            Text(
                                text = stringResource(Res.string.mdbx_token_select_all),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            if (sheet.rows.isEmpty()) {
                item(key = "empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                MonicaIcons.Navigation.passwords,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                            Text(
                                text = stringResource(Res.string.migration_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(sheet.rows, key = { it.id }) { row ->
                    TransferSelectableRow(
                        row = row,
                        checked = row.id in selectedIds,
                        enabled = !busy,
                        desktop = desktop,
                        onCheckedChange = { checked -> onToggleRow(row.id, checked) },
                    )
                }
            }
        }
        if (desktop) {
            Box(Modifier.matchParentSize()) {
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferEndpointCard(
    sheet: TransferSheet,
    multiPeers: Boolean,
    busy: Boolean,
    desktop: Boolean,
    onDirectChange: (Boolean) -> Unit,
    onSelectPeer: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    MonicaIcons.Settings.storage,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = colors.primary,
                )
                Text(
                    text = stringResource(Res.string.migration_endpoint),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (multiPeers) {
                    NativeBadgePill(
                        label = (sheet.peers.size + 1).toString(),
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TransferEndpointOption(
                    label = stringResource(Res.string.ux_local_vault),
                    icon = MonicaIcons.Field.source,
                    selected = !sheet.direct,
                    enabled = !busy,
                    desktop = desktop,
                    onClick = { onDirectChange(false) },
                    modifier = Modifier.testTag("migration-local"),
                )
                if (multiPeers) {
                    sheet.peers.forEachIndexed { index, peerLabel ->
                        TransferEndpointOption(
                            label = peerLabel,
                            icon = MonicaIcons.Settings.storage,
                            selected = sheet.direct && sheet.peerIndex == index,
                            enabled = !busy,
                            desktop = desktop,
                            onClick = { onSelectPeer(index) },
                            modifier = Modifier.testTag("migration-peer-$index"),
                        )
                    }
                } else {
                    val singlePeerLabel = when {
                        sheet.peerFormat != null && sheet.peerName != null -> transferLabel(sheet.peerFormat, sheet.peerName)
                        sheet.peers.isNotEmpty() -> sheet.peers.first()
                        else -> checkNotNull(sheet.peerName)
                    }
                    TransferEndpointOption(
                        label = singlePeerLabel,
                        icon = MonicaIcons.Settings.storage,
                        selected = sheet.direct,
                        enabled = !busy,
                        desktop = desktop,
                        onClick = { onDirectChange(true) },
                        modifier = Modifier.testTag("migration-direct"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferEndpointOption(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    desktop: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val motion = desktop && desktopMotionEnabled()
    val targetRadius = if (selected) DesktopExpressive.chipRadiusSelected else DesktopExpressive.chipRadiusIdle
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "TransferEndpointRadius",
    )
    val shape = RoundedCornerShape(if (motion) animatedRadius else targetRadius)
    val targetContainer = when {
        selected -> colors.secondaryContainer
        hovered && enabled -> colors.surfaceContainerHighest
        else -> colors.surfaceContainerHigh
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "TransferEndpointContainer",
    )
    val contentColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    val iconTint = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val border = when {
        desktop || selected -> null
        else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = if (enabled) 0.7f else 0.3f))
    }

    Surface(
        modifier = modifier
            .clip(shape)
            .rowMarker(interactions, enabled)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                interactionSource = interactions,
                indication = null,
                onClick = onClick,
            ),
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (selected) MonicaIcons.Action.check else icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = iconTint,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun transferLabel(format: LoginFormat, name: String): String {
    val label = stringResource(when (format) {
        LoginFormat.MDBX -> Res.string.mdbx_pc_title
        LoginFormat.KEEPASS -> Res.string.filter_keepass
        LoginFormat.BITWARDEN -> Res.string.filter_bitwarden
        LoginFormat.LOCAL -> Res.string.ux_local_vault
    })
    return if (name.startsWith("$label · ")) name else "$label · $name"
}

@Composable
private fun TransferRouteCard(
    sheet: TransferSheet,
    canSwitch: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val outbound = sheet.outbound
    val activePeerName = sheet.peerName ?: sheet.peers.getOrNull(sheet.peerIndex)
    val peer = if (sheet.direct) {
        when {
            sheet.peerFormat != null && activePeerName != null -> transferLabel(sheet.peerFormat, activePeerName)
            activePeerName != null -> activePeerName
            else -> stringResource(Res.string.ux_local_vault)
        }
    } else {
        stringResource(Res.string.ux_local_vault)
    }
    val primary = if (sheet.direct) transferLabel(sheet.nativeFormat, sheet.nativeName) else sheet.nativeName
    val sourceLabel = if (outbound) peer else primary
    val targetLabel = if (outbound) primary else peer
    val peerIcon = if (sheet.direct) MonicaIcons.Settings.storage else MonicaIcons.Field.source
    val sourceIcon = if (outbound) peerIcon else MonicaIcons.Settings.storage
    val targetIcon = if (outbound) MonicaIcons.Settings.storage else peerIcon
    val sourceRole = stringResource(Res.string.migration_source)
    val targetRole = stringResource(Res.string.migration_target)
    val fontScale = LocalDensity.current.fontScale

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            val stacked = maxWidth < 360.dp || fontScale > 1.35f
            val centerControl: @Composable () -> Unit = {
                if (canSwitch) {
                    FilledTonalIconButton(
                        onClick = onSwitch,
                        enabled = !busy,
                        modifier = Modifier.size(38.dp).testTag("migration-swap"),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ),
                    ) {
                        Icon(
                            MonicaIcons.Action.sync,
                            contentDescription = "$targetLabel → $sourceLabel",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    Surface(
                        modifier = Modifier.size(32.dp),
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh,
                        contentColor = colors.primary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (stacked) MonicaIcons.Action.expandMore else MonicaIcons.Navigation.forward,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }

            if (stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RouteEndpointChip(
                        role = sourceRole,
                        label = sourceLabel,
                        icon = sourceIcon,
                        emphasized = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    centerControl()
                    RouteEndpointChip(
                        role = targetRole,
                        label = targetLabel,
                        icon = targetIcon,
                        emphasized = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RouteEndpointChip(
                        role = sourceRole,
                        label = sourceLabel,
                        icon = sourceIcon,
                        emphasized = false,
                        modifier = Modifier.weight(1f),
                    )
                    centerControl()
                    RouteEndpointChip(
                        role = targetRole,
                        label = targetLabel,
                        icon = targetIcon,
                        emphasized = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RouteEndpointChip(
    role: String,
    label: String,
    icon: ImageVector,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (emphasized) colors.secondaryContainer.copy(alpha = 0.72f) else colors.surfaceContainerHigh,
        contentColor = if (emphasized) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = if (emphasized) colors.primary else colors.onSurfaceVariant,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = role,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (emphasized) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferOptionsCard(
    canMove: Boolean,
    move: Boolean,
    keepBoth: Boolean,
    busy: Boolean,
    desktop: Boolean,
    onMoveChange: (Boolean) -> Unit,
    onKeepBothChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = desktop && desktopMotionEnabled()
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.secondaryContainer,
        checkedContentColor = colors.onSecondaryContainer,
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                ToggleButton(
                    checked = !move,
                    onCheckedChange = { onMoveChange(false) },
                    enabled = !busy,
                    colors = toggleColors,
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 40.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(MonicaIcons.Action.copy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(Res.string.copy),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (!move) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ToggleButton(
                    checked = move,
                    onCheckedChange = { onMoveChange(true) },
                    enabled = !busy && canMove,
                    colors = toggleColors,
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 40.dp)
                        .testTag("migration-move"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(MonicaIcons.Navigation.forward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(Res.string.move),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (move) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = move,
                enter = if (motion) expandVertically(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) else EnterTransition.None,
                exit = if (motion) shrinkVertically(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) else ExitTransition.None,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceContainerHigh.copy(alpha = 0.75f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        MonicaIcons.Settings.info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.primary,
                    )
                    Text(
                        text = stringResource(Res.string.migration_move_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(Res.string.migration_conflict),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    ToggleButton(
                        checked = !keepBoth,
                        onCheckedChange = { onKeepBothChange(false) },
                        enabled = !busy,
                        colors = toggleColors,
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 40.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.qs_skip),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (!keepBoth) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ToggleButton(
                        checked = keepBoth,
                        onCheckedChange = { onKeepBothChange(true) },
                        enabled = !busy,
                        colors = toggleColors,
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 40.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.db_compare_both),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (keepBoth) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferSelectableRow(
    row: TransferRow,
    checked: Boolean,
    enabled: Boolean,
    desktop: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val shape = if (desktop) vaultRowShape(checked) else RoundedCornerShape(if (checked) 20.dp else 14.dp)
    val container = vaultRowColor(selected = checked, hovered = hovered)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .rowMarker(interactions, enabled)
            .testTag("migration-row-${row.id}")
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                interactionSource = interactions,
                indication = null,
                onValueChange = onCheckedChange,
            ),
        shape = shape,
        color = container,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .vaultSelectionMark(checked)
                .padding(start = if (checked) 16.dp else 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(12.dp),
                color = if (checked) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (checked) colors.onPrimaryContainer else colors.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Navigation.passwords, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                text = row.title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = if (checked) colors.onSecondaryContainer else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferReviewBody(
    sheet: TransferSheet,
    review: TransferReview,
    lossEntries: List<Map.Entry<TransferRole, Int>>,
    retainedEntries: List<Map.Entry<TransferRole, Int>>,
    acknowledged: Boolean,
    onAcknowledgedChange: (Boolean) -> Unit,
    busy: Boolean,
    desktop: Boolean,
) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val hasLosses = lossEntries.isNotEmpty()

    Box(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(
                    start = 24.dp,
                    end = if (desktop) 28.dp else 24.dp,
                    top = 14.dp,
                    bottom = 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TransferRouteCard(
                sheet = sheet,
                canSwitch = false,
                busy = busy,
                onSwitch = {},
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NativeBadgePill(
                    label = stringResource(if (review.move) Res.string.move else Res.string.copy),
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    icon = if (review.move) MonicaIcons.Navigation.forward else MonicaIcons.Action.copy,
                )
                NativeBadgePill(
                    label = "${stringResource(Res.string.migration_conflict)} · ${stringResource(if (review.keepBoth) Res.string.db_compare_both else Res.string.qs_skip)}",
                    containerColor = colors.surfaceContainerLow,
                    contentColor = colors.onSurfaceVariant,
                )
            }

            TransferMetricGrid(
                items = listOf(
                    TransferMetric(
                        label = stringResource(Res.string.bitwarden_selected),
                        count = review.selected,
                        containerColor = colors.surfaceContainerLow,
                        contentColor = colors.onSurface,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_write),
                        count = review.writing,
                        containerColor = if (review.writing > 0) colors.primaryContainer.copy(alpha = 0.65f) else colors.surfaceContainerLow,
                        contentColor = if (review.writing > 0) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_conflict),
                        count = review.conflicts,
                        containerColor = if (review.conflicts > 0) colors.tertiaryContainer.copy(alpha = 0.72f) else colors.surfaceContainerLow,
                        contentColor = if (review.conflicts > 0) colors.onTertiaryContainer else colors.onSurfaceVariant,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_skipped),
                        count = review.skipped,
                        containerColor = colors.surfaceContainerLow,
                        contentColor = if (review.skipped > 0) colors.onSurface else colors.onSurfaceVariant,
                    ),
                ),
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.banner,
                color = colors.surfaceContainerLow,
                contentColor = colors.onSurfaceVariant,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        MonicaIcons.Settings.info,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = colors.primary,
                    )
                    Text(
                        text = stringResource(Res.string.migration_new_id),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (retainedEntries.isNotEmpty()) {
                TransferRoleSummaryCard(
                    title = stringResource(Res.string.migration_kept),
                    icon = MonicaIcons.Settings.shield,
                    entries = retainedEntries,
                    containerColor = colors.secondaryContainer.copy(alpha = 0.55f),
                    contentColor = colors.onSecondaryContainer,
                    pillContainerColor = colors.surfaceContainerLowest.copy(alpha = 0.85f),
                    pillContentColor = colors.onSurface,
                )
            }

            if (hasLosses) {
                TransferRoleSummaryCard(
                    title = stringResource(Res.string.migration_loss),
                    icon = MonicaIcons.Field.warning,
                    entries = lossEntries,
                    containerColor = if (review.move) colors.errorContainer else colors.tertiaryContainer,
                    contentColor = if (review.move) colors.onErrorContainer else colors.onTertiaryContainer,
                    pillContainerColor = colors.surfaceContainerLowest.copy(alpha = 0.85f),
                    pillContentColor = if (review.move) colors.error else colors.onSurface,
                )
                if (review.move) {
                    DesktopInlineBanner(
                        icon = Icons.Default.ErrorOutline,
                        message = stringResource(Res.string.migration_blocked),
                        tone = DesktopBannerTone.ERROR,
                    )
                } else {
                    val ackInteractions = remember { MutableInteractionSource() }
                    val ackShape = RoundedCornerShape(16.dp)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ackShape)
                            .rowMarker(ackInteractions, !busy)
                            .testTag("migration-ack")
                            .toggleable(
                                value = acknowledged,
                                enabled = !busy,
                                role = Role.Checkbox,
                                interactionSource = ackInteractions,
                                indication = null,
                                onValueChange = onAcknowledgedChange,
                            ),
                        shape = ackShape,
                        color = if (acknowledged) colors.secondaryContainer else colors.surfaceContainerLow,
                        contentColor = if (acknowledged) colors.onSecondaryContainer else colors.onSurface,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked = acknowledged, onCheckedChange = null, enabled = !busy)
                            Text(
                                text = stringResource(Res.string.migration_ack),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        if (desktop) {
            Box(Modifier.matchParentSize()) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun TransferResultBody(
    sheet: TransferSheet,
    result: TransferResult,
    desktop: Boolean,
) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme

    Box(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(
                    start = 24.dp,
                    end = if (desktop) 28.dp else 24.dp,
                    top = 14.dp,
                    bottom = 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TransferRouteCard(
                sheet = sheet,
                canSwitch = false,
                busy = false,
                onSwitch = {},
            )

            if (result.failed) {
                DesktopInlineBanner(
                    icon = Icons.Default.ErrorOutline,
                    message = stringResource(Res.string.migration_failed),
                    tone = DesktopBannerTone.ERROR,
                )
            }

            TransferMetricGrid(
                items = listOf(
                    TransferMetric(
                        label = stringResource(Res.string.migration_verified),
                        count = result.verified,
                        containerColor = if (result.verified > 0 && !result.failed) colors.primaryContainer.copy(alpha = 0.65f) else colors.surfaceContainerLow,
                        contentColor = if (result.verified > 0 && !result.failed) colors.onPrimaryContainer else colors.onSurface,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_moved),
                        count = result.moved,
                        containerColor = if (result.moved > 0) colors.secondaryContainer.copy(alpha = 0.72f) else colors.surfaceContainerLow,
                        contentColor = if (result.moved > 0) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_skipped),
                        count = result.skipped,
                        containerColor = colors.surfaceContainerLow,
                        contentColor = if (result.skipped > 0) colors.onSurface else colors.onSurfaceVariant,
                    ),
                    TransferMetric(
                        label = stringResource(Res.string.migration_uncertain),
                        count = result.unverified,
                        containerColor = if (result.unverified > 0) colors.tertiaryContainer else colors.surfaceContainerLow,
                        contentColor = if (result.unverified > 0) colors.onTertiaryContainer else colors.onSurfaceVariant,
                    ),
                ),
            )
        }
        if (desktop) {
            Box(Modifier.matchParentSize()) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

private data class TransferMetric(
    val label: String,
    val count: Int,
    val containerColor: Color,
    val contentColor: Color,
)

@Composable
private fun TransferMetricGrid(items: List<TransferMetric>) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 320.dp && fontScale <= 1.4f) 2 else 1
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { metric ->
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            shape = RoundedCornerShape(18.dp),
                            color = metric.containerColor,
                            contentColor = metric.contentColor,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = metric.count.toString(),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = metric.contentColor,
                                )
                                Text(
                                    text = metric.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = metric.contentColor.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferRoleSummaryCard(
    title: String,
    icon: ImageVector,
    entries: List<Map.Entry<TransferRole, Int>>,
    containerColor: Color,
    contentColor: Color,
    pillContainerColor: Color,
    pillContentColor: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = contentColor)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                entries.forEach { (role, count) ->
                    NativeBadgePill(
                        label = "${roleLabel(role)} · $count",
                        containerColor = pillContainerColor,
                        contentColor = pillContentColor,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TransferDialogFooter(
    review: TransferReview?,
    result: TransferResult?,
    reviewHasLosses: Boolean,
    acknowledged: Boolean,
    canReview: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onConfirm: () -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        when {
            result != null -> {
                Button(
                    onClick = onDismiss,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("migration-close"),
                ) {
                    Text(stringResource(Res.string.close))
                }
            }
            review != null -> {
                val blockedByLoss = reviewHasLosses && review.move
                val requiresAck = reviewHasLosses && !review.move
                val canConfirm = !busy && review.canConfirm && !blockedByLoss && (!requiresAck || acknowledged)
                TextButton(
                    onClick = onBack,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(MonicaIcons.Navigation.back, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.back))
                }
                Button(
                    onClick = onConfirm,
                    enabled = canConfirm,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("migration-confirm"),
                ) {
                    Text(stringResource(Res.string.confirm))
                }
            }
            else -> {
                TextButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("migration-close"),
                ) {
                    Text(stringResource(Res.string.close))
                }
                Button(
                    onClick = onReview,
                    enabled = canReview,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("migration-review"),
                ) {
                    Text(stringResource(Res.string.migration_review))
                }
            }
        }
    }
}
