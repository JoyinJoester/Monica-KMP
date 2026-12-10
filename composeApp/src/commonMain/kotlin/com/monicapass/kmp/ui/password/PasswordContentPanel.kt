package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalPasswordReduceAnimations = staticCompositionLocalOf { false }

/** Android EntryContentPanel: changes belong to the parent draft, both Back and Confirm close. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordContentPanel(
    section: PasswordContentSection, summary: String, onRemove: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null, onMoveDown: (() -> Unit)? = null,
    requestedOpen: Boolean = false, onOpenHandled: () -> Unit = {},
    editorContent: (@Composable (() -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by remember(section) { mutableStateOf(false) }
    LaunchedEffect(requestedOpen) { if (requestedOpen) { open = true; onOpenHandled() } }
    var menu by remember(section) { mutableStateOf(false) }
    var remove by remember(section) { mutableStateOf(false) }
    val pin = LocalPinnableContainer.current
    DisposableEffect(pin, open, menu, remove) {
        val handle = if (open || menu || remove) pin?.pin() else null
        onDispose { handle?.release() }
    }
    val up = stringResource(Res.string.move_up)
    val down = stringResource(Res.string.move_down)
    val title = passwordContentSectionLabel(section)
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().testTag("content_panel_${section.name}").semantics {
            customActions = buildList {
                onMoveUp?.let { add(CustomAccessibilityAction(up) { it(); true }) }
                onMoveDown?.let { add(CustomAccessibilityAction(down) { it(); true }) }
            }
        },
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
        border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (desktop) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(passwordContentSectionIcon(section), null, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Icon(if (section == PasswordContentSection.ATTACHMENTS) MonicaIcons.Action.image else MonicaIcons.Field.notes, null, tint = colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = if (desktop) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                )
                Text(summary.ifBlank { title }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("content_actions_${section.name}")) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                MonicaDropdownMenu(menu, onDismissRequest = { menu = false },
                    style = MonicaMenuStyle.EDITOR) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.edit)) }, onClick = { menu = false; open = true },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit, null) })
                    onMoveUp?.let { action -> MonicaDropdownMenuItem(text = { Text(up) }, onClick = { menu = false; action() },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandLess, null) }) }
                    onMoveDown?.let { action -> MonicaDropdownMenuItem(text = { Text(down) }, onClick = { menu = false; action() },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandMore, null) }) }
                    if (onRemove != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.delete)) }, onClick = { menu = false; remove = true },
                        destructive = true,
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) })
                }
            }
        }
    }
    if (remove) PasswordDestructiveDialog(stringResource(Res.string.delete), stringResource(Res.string.migration_password_content_remove),
        stringResource(Res.string.delete), { remove = false }, { remove = false; onRemove?.invoke() })
    if (open && editorContent != null) editorContent { open = false }
    else if (open) FullScreenDialog(onDismissRequest = { open = false }) {
        val canvasColor = if (desktop) colors.surfaceContainerLowest else colors.surface
        Scaffold(
            modifier = Modifier.fillMaxSize().testTag("content_detail_${section.name}"),
            containerColor = canvasColor,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = canvasColor),
                        title = {
                            Text(
                                title,
                                style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.Bold else null,
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { open = false }, modifier = Modifier.testTag("content_detail_back")) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
                        },
                        actions = {
                            if (desktop) {
                                Button(
                                    onClick = { open = false },
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.padding(end = 12.dp),
                                ) { Text(stringResource(Res.string.confirm)) }
                            } else {
                                TextButton(onClick = { open = false }) { Text(stringResource(Res.string.confirm)) }
                            }
                        },
                    )
                    if (desktop) HorizontalDivider(color = com.monicapass.kmp.ui.desktop.desktopHairlineColor())
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .testTag("content_detail_scroll")
                        .padding(horizontal = if (desktop) 24.dp else 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun Modifier.passwordContentSizeMotion(): Modifier = if (LocalPasswordReduceAnimations.current) this else animateContentSize(
    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
    alignment = Alignment.TopStart,
)
