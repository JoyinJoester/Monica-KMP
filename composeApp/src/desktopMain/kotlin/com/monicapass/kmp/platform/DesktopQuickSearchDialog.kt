@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalComposeUiApi::class,
    ExperimentalLayoutApi::class,
)

package com.monicapass.kmp.platform

import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.platform.globalfill.GlobalFillMessage
import com.monicapass.kmp.platform.globalfill.globalFillMessageText
import com.monicapass.kmp.presentation.VaultSearchQuery
import com.monicapass.kmp.presentation.unifiedVaultTitleSortKey
import com.monicapass.kmp.presentation.vaultTitleNeedsTransliteration
import com.monicapass.kmp.providers.ProviderSearchIssue
import com.monicapass.kmp.providers.ProviderSearchKind
import com.monicapass.kmp.providers.ProviderSearchResult
import com.monicapass.kmp.ui.providers.searchMetadata
import com.monicapass.kmp.providers.ProviderSearchSource
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.MonicaSmoothHeightReveal
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheel
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.clear_search
import monica_kmp.composeapp.generated.resources.credential_request_shortcuts
import monica_kmp.composeapp.generated.resources.global_fill_apply
import monica_kmp.composeapp.generated.resources.global_fill_close
import monica_kmp.composeapp.generated.resources.global_fill_shortcut
import monica_kmp.composeapp.generated.resources.global_fill_shortcut_hint
import monica_kmp.composeapp.generated.resources.global_fill_shortcut_invalid
import monica_kmp.composeapp.generated.resources.global_fill_unnamed
import monica_kmp.composeapp.generated.resources.loading
import monica_kmp.composeapp.generated.resources.providers_all
import monica_kmp.composeapp.generated.resources.providers_error_failed
import monica_kmp.composeapp.generated.resources.providers_search_all
import monica_kmp.composeapp.generated.resources.providers_search_empty
import monica_kmp.composeapp.generated.resources.providers_search_local
import monica_kmp.composeapp.generated.resources.providers_search_locked
import monica_kmp.composeapp.generated.resources.providers_search_protected
import monica_kmp.composeapp.generated.resources.providers_search_reauthenticate
import monica_kmp.composeapp.generated.resources.providers_search_unavailable
import monica_kmp.composeapp.generated.resources.search
import org.jetbrains.compose.resources.stringResource

/**
 * Standalone desktop quick-search dialog for connected vaults.
 * Search-and-open only: never resolves credentials or triggers autofill.
 */
@Composable
internal fun DesktopQuickSearchDialog(
    results: List<ProviderSearchResult>,
    sources: List<ProviderSearchSource>,
    busy: Boolean,
    failed: Boolean,
    shortcut: String?,
    shortcutBusy: Boolean,
    shortcutMessage: GlobalFillMessage,
    onShortcut: ((String) -> Unit)?,
    onOpen: (ProviderSearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    TrackDesktopModal()

    val localLabel = stringResource(Res.string.providers_search_local)
    var query by remember { mutableStateOf("") }
    var selectedSource by remember { mutableStateOf<QuickSourceKey?>(null) }
    var shortcutEditorOpen by remember(onShortcut != null) { mutableStateOf(false) }
    var shortcutDraft by remember(shortcut) { mutableStateOf(shortcut.orEmpty()) }
    var localShortcutInvalid by remember(shortcut) { mutableStateOf(false) }
    var consumedEscapeDown by remember { mutableStateOf(false) }

    val searchFocus = remember { FocusRequester() }
    val shortcutFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val uniqueResults = remember(results) { results.distinctBy { it.identity } }
    val uniqueSources = remember(sources) {
        sources.distinctBy { Triple(it.kind, it.sourceId, it.issue) }
    }

    val titlesToTransliterate = remember(uniqueResults) {
        uniqueResults.asSequence().map { it.title }.filter(::vaultTitleNeedsTransliteration).toSet()
    }
    var transliteratedKeys by remember(titlesToTransliterate) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(titlesToTransliterate) {
        if (titlesToTransliterate.isNotEmpty()) {
            transliteratedKeys = withContext(Dispatchers.Default) {
                titlesToTransliterate.associateWith { ensureActive(); unifiedVaultTitleSortKey(it) }
            }
        }
    }

    val sourceOptions = remember(uniqueResults, uniqueSources, localLabel) {
        buildQuickSourceOptions(uniqueResults, uniqueSources, localLabel)
    }
    val activeSource = selectedSource?.takeIf { key -> sourceOptions.any { it.key == key } }

    val filteredResults = remember(uniqueResults, activeSource, query, localLabel, transliteratedKeys) {
        val search = if (query.isBlank()) null else VaultSearchQuery(query)
        uniqueResults.filter { item ->
            val key = QuickSourceKey(item.kind, item.sourceId)
            if (activeSource != null && activeSource != key) return@filter false
            if (search == null) return@filter true
            val resolvedSource = resolveSourceName(item.kind, item.sourceName, localLabel)
            val kindLabel = sourceKindLabel(item.kind, localLabel)
            search.matches(
                title = item.title,
                source = resolvedSource,
                subtitle = item.username,
                values = item.keywords + listOf(item.website, item.sourceName, kindLabel),
                latin = transliteratedKeys[item.title],
            )
        }
    }
    val filteredSources = remember(uniqueSources, activeSource) {
        uniqueSources.filter { activeSource == null || activeSource == QuickSourceKey(it.kind, it.sourceId) }
    }

    var activeIdentity by remember(query, activeSource) { mutableStateOf<String?>(null) }
    // Consecutive key events can arrive before the next composition.
    fun selectedIndex() = filteredResults.indexOfFirst { it.identity == activeIdentity }.coerceAtLeast(0)
    val activeResult = filteredResults.getOrNull(selectedIndex())

    LaunchedEffect(query, activeSource) {
        listState.scrollToItem(0)
    }
    LaunchedEffect(activeIdentity) {
        val index = filteredResults.indexOfFirst { it.identity == activeIdentity }
        if (index >= 0) {
            val fullyVisible = listState.layoutInfo.visibleItemsInfo.any {
                it.index == index && it.offset >= 0 &&
                    it.offset + it.size <= listState.layoutInfo.viewportEndOffset
            }
            if (!fullyVisible) listState.scrollToItem(index)
        }
    }

    fun moveSelection(delta: Int) {
        if (filteredResults.isEmpty()) return
        val next = (selectedIndex() + delta).coerceIn(0, filteredResults.lastIndex)
        activeIdentity = filteredResults[next].identity
    }

    fun submitShortcut() {
        val handler = onShortcut ?: return
        if (shortcutBusy) return
        val validated = GlobalFillShortcut.parse(shortcutDraft)
        localShortcutInvalid = validated == null
        if (validated != null) {
            shortcutDraft = validated.canonicalLabel
            handler(validated.canonicalLabel)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            animateTransition = false,
        ),
    ) {
        val palette = rememberQuickSearchPalette()
        val fontScale = LocalDensity.current.fontScale

        BoxWithConstraints(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            val dialogWidth = maxWidth
                .coerceAtMost(620.dp)
                .coerceAtLeast(240.dp.coerceAtMost(maxWidth))
            val dialogMaxHeight = maxHeight
                .coerceAtMost(700.dp)
                .coerceAtLeast(220.dp.coerceAtMost(maxHeight))
            val compactLayout = dialogWidth < 460.dp || fontScale >= 1.35f
            val horizontalInset = if (compactLayout) 16.dp else 20.dp

            Surface(
                modifier = Modifier
                    .width(dialogWidth)
                    .heightIn(max = dialogMaxHeight)
                    .then(rememberDesktopEntrance("desktop_quick_search", modal = true))
                    .testTag("desktop_quick_search_dialog")
                    .onPreviewKeyEvent { event ->
                        if (event.key != Key.Escape || event.hasAnyModifier()) return@onPreviewKeyEvent false
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                if (!consumedEscapeDown) {
                                    consumedEscapeDown = true
                                    if (shortcutEditorOpen) shortcutEditorOpen = false else onDismiss()
                                }
                                true
                            }
                            KeyEventType.KeyUp -> {
                                val consumed = consumedEscapeDown
                                consumedEscapeDown = false
                                consumed
                            }
                            else -> false
                        }
                    },
                shape = DesktopExpressive.dialog,
                color = palette.dialogContainer,
                border = BorderStroke(1.dp, palette.dialogBorder),
                tonalElevation = 0.dp,
                shadowElevation = if (palette.isLight) 10.dp else 16.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = horizontalInset,
                                end = horizontalInset,
                                top = if (compactLayout) 16.dp else 18.dp,
                                bottom = 10.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickSearchHeader(
                            busy = busy,
                            failed = failed,
                            shortcut = shortcut,
                            shortcutEditable = onShortcut != null,
                            shortcutEditorOpen = shortcutEditorOpen,
                            hasShortcutError = shortcutMessage != GlobalFillMessage.NONE || localShortcutInvalid,
                            compactLayout = compactLayout,
                            onToggleShortcutEditor = { shortcutEditorOpen = !shortcutEditorOpen },
                            onDismiss = onDismiss,
                        )

                        if (shortcutMessage != GlobalFillMessage.NONE) {
                            DesktopInlineBanner(
                                icon = if (shortcutMessage == GlobalFillMessage.SHORTCUT_SAVE_FAILED) {
                                    MonicaIcons.Field.warning
                                } else {
                                    Icons.Default.ErrorOutline
                                },
                                message = globalFillMessageText(shortcutMessage),
                                tone = if (shortcutMessage == GlobalFillMessage.SHORTCUT_SAVE_FAILED) {
                                    DesktopBannerTone.WARNING
                                } else {
                                    DesktopBannerTone.ERROR
                                },
                                modifier = Modifier
                                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                                    .testTag("desktop_quick_shortcut_message"),
                            )
                        }

                        if (onShortcut != null) {
                            MonicaSmoothHeightReveal(visible = shortcutEditorOpen) {
                                LaunchedEffect(shortcutEditorOpen) {
                                    if (shortcutEditorOpen) shortcutFocus.requestFocus()
                                }
                                QuickSearchShortcutEditor(
                                    draft = shortcutDraft,
                                    onDraftChange = {
                                        shortcutDraft = it.take(80)
                                        localShortcutInvalid = false
                                    },
                                    busy = shortcutBusy,
                                    localInvalid = localShortcutInvalid &&
                                        shortcutMessage != GlobalFillMessage.SHORTCUT_INVALID,
                                    compactLayout = compactLayout,
                                    maxEditorHeight = (dialogMaxHeight * 0.42f).coerceAtLeast(140.dp),
                                    focusRequester = shortcutFocus,
                                    palette = palette,
                                    onApply = ::submitShortcut,
                                )
                            }
                        }

                        LaunchedEffect(shortcutEditorOpen) {
                            if (!shortcutEditorOpen) searchFocus.requestFocus()
                        }
                        QuickSearchQueryField(
                            query = query,
                            onQueryChange = { query = it.take(256) },
                            focusRequester = searchFocus,
                            palette = palette,
                            onMoveUp = { moveSelection(-1) },
                            onMoveDown = { moveSelection(1) },
                            onOpenActive = { filteredResults.getOrNull(selectedIndex())?.let(onOpen) },
                        )

                        if (busy) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .testTag("desktop_quick_progress"),
                            )
                        }

                        if (failed) {
                            DesktopInlineBanner(
                                icon = Icons.Default.ErrorOutline,
                                message = stringResource(Res.string.providers_error_failed),
                                tone = DesktopBannerTone.ERROR,
                                modifier = Modifier
                                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                                    .testTag("desktop_quick_error"),
                            )
                        }

                        if (sourceOptions.size > 1) {
                            QuickSearchSourceFilterBar(
                                options = sourceOptions,
                                selected = activeSource,
                                onSelect = {
                                    selectedSource = it
                                    searchFocus.requestFocus()
                                },
                            )
                        }
                    }

                    HorizontalDivider(color = desktopHairlineColor())

                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                    ) {
                        if (busy && filteredResults.isEmpty() && filteredSources.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = horizontalInset, vertical = 32.dp)
                                    .testTag("desktop_quick_loading"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                MonicaLoadingIndicator(modifier = Modifier.size(36.dp))
                                Text(
                                    text = stringResource(Res.string.loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("desktop_quick_results"),
                                contentPadding = PaddingValues(
                                    start = horizontalInset,
                                    end = horizontalInset + 6.dp,
                                    top = 10.dp,
                                    bottom = 12.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(filteredResults, key = { it.identity }) { result ->
                                    val isSelected = activeResult?.identity == result.identity
                                    QuickSearchResultRow(
                                        result = result,
                                        sourceLabel = resolveSourceName(result.kind, result.sourceName, localLabel),
                                        selected = isSelected,
                                        compactLayout = compactLayout,
                                        onOpen = { onOpen(result) },
                                    )
                                }

                                if (!busy && filteredResults.isEmpty()) {
                                    item(key = "quick_search_empty") {
                                        QuickSearchEmptyState(compactLayout = compactLayout)
                                    }
                                }

                                if (filteredSources.isNotEmpty()) {
                                    if (filteredResults.isNotEmpty() || !busy) {
                                        item(key = "quick_sources_divider") {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(vertical = 4.dp),
                                                color = desktopHairlineColor(),
                                            )
                                        }
                                    }
                                    items(
                                        items = filteredSources,
                                        key = { "source:${it.kind.name}:${it.sourceId}:${it.issue.name}" },
                                    ) { source ->
                                        QuickSearchSourceIssueRow(
                                            source = source,
                                            localLabel = localLabel,
                                            compactLayout = compactLayout,
                                            palette = palette,
                                        )
                                    }
                                }
                            }
                            DesktopListScrollbar(
                                state = listState,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }

                    QuickSearchFooter(
                        horizontalInset = horizontalInset,
                        compactLayout = compactLayout,
                    )
                }
            }
        }
    }
}

@Immutable
private data class QuickSearchPalette(
    val isLight: Boolean,
    val dialogContainer: Color,
    val dialogBorder: Color,
    val searchContainer: Color,
    val searchFocusedContainer: Color,
    val searchIdleBorder: Color,
    val cardContainer: Color,
    val subtleBorder: Color,
)

@Composable
private fun rememberQuickSearchPalette(): QuickSearchPalette {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val isOled = !isLight && colors.background.luminance() < 0.01f
    return QuickSearchPalette(
        isLight = isLight,
        dialogContainer = when {
            isLight -> colors.surfaceContainerLowest
            isOled -> colors.surfaceContainerLow
            else -> colors.surfaceContainerHigh
        },
        dialogBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.40f
                isLight -> 0.24f
                else -> 0.30f
            },
        ),
        searchContainer = when {
            isLight -> colors.surfaceContainer
            isOled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        },
        searchFocusedContainer = when {
            isLight -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerHighest
        },
        searchIdleBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.44f
                isLight -> 0.32f
                else -> 0.36f
            },
        ),
        cardContainer = when {
            isLight -> colors.surfaceContainerLow
            else -> colors.surfaceContainer
        },
        subtleBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.32f
                isLight -> 0.20f
                else -> 0.24f
            },
        ),
    )
}

private data class QuickSourceKey(val kind: ProviderSearchKind, val sourceId: String)

private data class QuickSourceOption(
    val key: QuickSourceKey,
    val label: String,
    val resultCount: Int,
    val hasIssue: Boolean,
)

private fun buildQuickSourceOptions(
    results: List<ProviderSearchResult>,
    sources: List<ProviderSearchSource>,
    localLabel: String,
): List<QuickSourceOption> {
    val counts = LinkedHashMap<QuickSourceKey, Int>()
    val labels = LinkedHashMap<QuickSourceKey, String>()
    val issueKeys = HashSet<QuickSourceKey>()

    results.forEach { item ->
        val key = QuickSourceKey(item.kind, item.sourceId)
        counts[key] = (counts[key] ?: 0) + 1
        labels.putIfAbsent(key, resolveSourceName(item.kind, item.sourceName, localLabel))
    }
    sources.forEach { source ->
        val key = QuickSourceKey(source.kind, source.sourceId)
        issueKeys += key
        labels.putIfAbsent(key, resolveSourceName(source.kind, source.name, localLabel))
    }
    return labels.entries.map { (key, label) ->
        QuickSourceOption(
            key = key,
            label = label,
            resultCount = counts[key] ?: 0,
            hasIssue = key in issueKeys,
        )
    }
}

private fun resolveSourceName(kind: ProviderSearchKind, rawName: String, localLabel: String): String =
    rawName.trim().ifEmpty { sourceKindLabel(kind, localLabel) }

private fun sourceKindLabel(kind: ProviderSearchKind, localLabel: String): String = when (kind) {
    ProviderSearchKind.LOCAL -> localLabel
    ProviderSearchKind.KEEPASS -> "KeePass"
    ProviderSearchKind.BITWARDEN -> "Bitwarden"
    ProviderSearchKind.MDBX -> "MDBX"
}

private fun sourceKindIcon(kind: ProviderSearchKind): ImageVector = when (kind) {
    ProviderSearchKind.LOCAL -> MonicaIcons.Field.source
    ProviderSearchKind.KEEPASS -> MonicaIcons.Field.key
    ProviderSearchKind.BITWARDEN -> MonicaIcons.Settings.shield
    ProviderSearchKind.MDBX -> MonicaIcons.Action.archive
}

@Composable
private fun sourceKindBadgeColors(kind: ProviderSearchKind, active: Boolean): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    if (active) return colors.primary to colors.onPrimary
    return when (kind) {
        ProviderSearchKind.LOCAL -> colors.primaryContainer to colors.onPrimaryContainer
        ProviderSearchKind.KEEPASS -> colors.secondaryContainer to colors.onSecondaryContainer
        ProviderSearchKind.BITWARDEN -> colors.tertiaryContainer to colors.onTertiaryContainer
        ProviderSearchKind.MDBX -> colors.surfaceContainerHighest to colors.primary
    }
}

private data class SourceIssueVisual(
    val icon: ImageVector,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val iconContainer: Color,
    val iconTint: Color,
)

@Composable
private fun rememberSourceIssueVisual(issue: ProviderSearchIssue): SourceIssueVisual {
    val colors = MaterialTheme.colorScheme
    return when (issue) {
        ProviderSearchIssue.LOCKED -> SourceIssueVisual(
            icon = MonicaIcons.Navigation.passwords,
            label = stringResource(Res.string.providers_search_locked),
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            iconContainer = colors.secondaryContainer,
            iconTint = colors.onSecondaryContainer,
        )
        ProviderSearchIssue.UNAVAILABLE -> SourceIssueVisual(
            icon = MonicaIcons.Action.cloudOff,
            label = stringResource(Res.string.providers_search_unavailable),
            containerColor = colors.errorContainer.copy(alpha = 0.56f),
            contentColor = colors.onErrorContainer,
            iconContainer = colors.errorContainer,
            iconTint = colors.error,
        )
        ProviderSearchIssue.REAUTHENTICATE -> SourceIssueVisual(
            icon = MonicaIcons.Action.refresh,
            label = stringResource(Res.string.providers_search_reauthenticate),
            containerColor = colors.tertiaryContainer.copy(alpha = 0.72f),
            contentColor = colors.onTertiaryContainer,
            iconContainer = colors.tertiaryContainer,
            iconTint = colors.onTertiaryContainer,
        )
        ProviderSearchIssue.PROTECTED -> SourceIssueVisual(
            icon = MonicaIcons.Field.security,
            label = stringResource(Res.string.providers_search_protected),
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            iconContainer = colors.primaryContainer.copy(alpha = 0.72f),
            iconTint = colors.onPrimaryContainer,
        )
    }
}

@Composable
private fun QuickSearchHeader(
    busy: Boolean,
    failed: Boolean,
    shortcut: String?,
    shortcutEditable: Boolean,
    shortcutEditorOpen: Boolean,
    hasShortcutError: Boolean,
    compactLayout: Boolean,
    onToggleShortcutEditor: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val closeLabel = stringResource(Res.string.global_fill_close)
    val showShortcutControl = shortcutEditable || !shortcut.isNullOrBlank()

    val shortcutControl: @Composable () -> Unit = {
        val displayShortcut = shortcut?.trim().orEmpty()
        if (shortcutEditable) {
            val buttonLabel = displayShortcut.ifEmpty { stringResource(Res.string.global_fill_shortcut) }
            DesktopTooltip(stringResource(Res.string.global_fill_shortcut)) {
                ToggleButton(
                    checked = shortcutEditorOpen,
                    onCheckedChange = { onToggleShortcutEditor() },
                    colors = ToggleButtonDefaults.colors(
                        containerColor = if (hasShortcutError) colors.errorContainer else colors.surfaceContainerHigh,
                        contentColor = if (hasShortcutError) colors.onErrorContainer else colors.onSurfaceVariant,
                        checkedContainerColor = colors.secondaryContainer,
                        checkedContentColor = colors.onSecondaryContainer,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .testTag("desktop_quick_shortcut_toggle"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Keyboard,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = buttonLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = if (displayShortcut.isNotEmpty()) FontFamily.Monospace else FontFamily.Default,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (shortcutEditorOpen) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        } else if (displayShortcut.isNotEmpty()) {
            DesktopMetaPill(
                label = displayShortcut,
                icon = Icons.Outlined.Keyboard,
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurfaceVariant,
                modifier = Modifier.testTag("desktop_quick_shortcut_badge"),
            )
        }
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MonicaMorphingMedallion(
                icon = if (failed) Icons.Default.ErrorOutline else MonicaIcons.Action.search,
                active = busy || failed,
                containerColor = if (failed) colors.errorContainer else colors.primaryContainer,
                contentColor = if (failed) colors.onErrorContainer else colors.onPrimaryContainer,
                idlePolygon = MaterialShapes.Cookie7Sided,
                activePolygon = MaterialShapes.SoftBurst,
                busy = busy,
                size = if (compactLayout) 38.dp else 42.dp,
                iconSize = if (compactLayout) 18.dp else 20.dp,
            )

            Text(
                text = stringResource(Res.string.providers_search_all),
                style = if (compactLayout) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )

            if (showShortcutControl && !compactLayout) {
                shortcutControl()
            }

            DesktopTooltip(closeLabel) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHighest.copy(alpha = 0.72f),
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("desktop_quick_close"),
                    ) {
                        Icon(
                            imageVector = MonicaIcons.Action.clear,
                            contentDescription = closeLabel,
                            modifier = Modifier.size(17.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (showShortcutControl && compactLayout) {
            shortcutControl()
        }
    }
}

@Composable
private fun QuickSearchShortcutEditor(
    draft: String,
    onDraftChange: (String) -> Unit,
    busy: Boolean,
    localInvalid: Boolean,
    compactLayout: Boolean,
    maxEditorHeight: Dp,
    focusRequester: FocusRequester,
    palette: QuickSearchPalette,
    onApply: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var consumedEnterDown by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("desktop_quick_shortcut_panel"),
        shape = DesktopExpressive.banner,
        color = palette.cardContainer,
        border = BorderStroke(1.dp, palette.subtleBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxEditorHeight)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val inputField: @Composable (Modifier) -> Unit = { fieldModifier ->
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    enabled = !busy,
                    singleLine = true,
                    isError = localInvalid,
                    label = { Text(stringResource(Res.string.global_fill_shortcut)) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    shape = DesktopExpressive.field,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onApply() }),
                    modifier = fieldModifier
                        .focusRequester(focusRequester)
                        .testTag("desktop_quick_shortcut_input")
                        .onPreviewKeyEvent { event ->
                            if (!event.isPlainEnter()) return@onPreviewKeyEvent false
                            when (event.type) {
                                KeyEventType.KeyDown -> {
                                    consumedEnterDown = true
                                    onApply()
                                    true
                                }
                                KeyEventType.KeyUp -> {
                                    val consumed = consumedEnterDown
                                    consumedEnterDown = false
                                    consumed
                                }
                                else -> false
                            }
                        },
                )
            }

            val applyButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                Button(
                    onClick = onApply,
                    enabled = !busy,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = buttonModifier
                        .heightIn(min = 44.dp)
                        .testTag("desktop_quick_shortcut_apply"),
                ) {
                    if (busy) {
                        MonicaLoadingIndicator(
                            modifier = Modifier
                                .size(16.dp)
                                .clearAndSetSemantics {},
                            color = colors.onPrimaryContainer,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = stringResource(Res.string.global_fill_apply),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (compactLayout) {
                inputField(Modifier.fillMaxWidth())
                applyButton(Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    inputField(Modifier.weight(1f))
                    applyButton(Modifier)
                }
            }

            Text(
                text = stringResource(Res.string.global_fill_shortcut_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                softWrap = true,
            )

            if (localInvalid) {
                Text(
                    text = stringResource(Res.string.global_fill_shortcut_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.error,
                    softWrap = true,
                    modifier = Modifier
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag("desktop_quick_shortcut_error"),
                )
            }
        }
    }
}

@Composable
private fun QuickSearchQueryField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    palette: QuickSearchPalette,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onOpenActive: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motionEnabled = desktopMotionEnabled()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    var consumedEnterDown by remember { mutableStateOf(false) }

    val cornerSpec: AnimationSpec<Dp> = if (motionEnabled) MaterialTheme.motionScheme.fastSpatialSpec() else snap()
    val colorSpec: AnimationSpec<Color> = if (motionEnabled) MaterialTheme.motionScheme.fastEffectsSpec() else snap()

    val radius by animateDpAsState(
        targetValue = if (focused) 14.dp else 18.dp,
        animationSpec = cornerSpec,
        label = "quickSearchFieldRadius",
    )
    val container by animateColorAsState(
        targetValue = if (focused) palette.searchFocusedContainer else palette.searchContainer,
        animationSpec = colorSpec,
        label = "quickSearchFieldBg",
    )
    val border by animateColorAsState(
        targetValue = if (focused) colors.primary else palette.searchIdleBorder,
        animationSpec = colorSpec,
        label = "quickSearchFieldBorder",
    )

    val fieldShape = RoundedCornerShape(radius.coerceAtLeast(0.dp))
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = fieldShape,
        color = container,
        border = BorderStroke(if (focused) 1.5.dp else 1.dp, border),
    ) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            interactionSource = interactions,
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = {
                Text(
                    text = stringResource(Res.string.search),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = MonicaIcons.Action.search,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (focused) colors.primary else colors.onSurfaceVariant,
                )
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    val clearLabel = stringResource(Res.string.clear_search)
                    DesktopTooltip(clearLabel) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = MonicaIcons.Action.clear,
                                contentDescription = clearLabel,
                                modifier = Modifier.size(18.dp),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onOpenActive() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                focusedTextColor = colors.onSurface,
                unfocusedTextColor = colors.onSurface,
                cursorColor = colors.primary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag("desktop_quick_query")
                .onPreviewKeyEvent { event ->
                    if (event.hasAnyModifier()) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> if (event.type == KeyEventType.KeyDown) {
                            onMoveDown()
                            true
                        } else {
                            false
                        }
                        Key.DirectionUp -> if (event.type == KeyEventType.KeyDown) {
                            onMoveUp()
                            true
                        } else {
                            false
                        }
                        Key.Enter, Key.NumPadEnter -> when (event.type) {
                            KeyEventType.KeyDown -> {
                                consumedEnterDown = true
                                onOpenActive()
                                true
                            }
                            KeyEventType.KeyUp -> {
                                val consumed = consumedEnterDown
                                consumedEnterDown = false
                                consumed
                            }
                            else -> false
                        }
                        else -> false
                    }
                },
        )
    }
}

@Composable
private fun QuickSearchSourceFilterBar(
    options: List<QuickSourceOption>,
    selected: QuickSourceKey?,
    onSelect: (QuickSourceKey?) -> Unit,
) {
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .desktopHorizontalWheel(scroll)
            .horizontalScroll(scroll)
            .testTag("desktop_quick_source_filters"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveFilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            selectionRole = Role.RadioButton,
            label = {
                Text(
                    text = stringResource(Res.string.providers_all),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = if (selected == null) {
                { Icon(MonicaIcons.Action.check, contentDescription = null, modifier = Modifier.size(16.dp)) }
            } else {
                null
            },
            modifier = Modifier.testTag("desktop_quick_source_all"),
        )

        options.forEach { option ->
            val isSelected = selected == option.key
            val chipLabel = if (option.resultCount > 0) "${option.label} · ${option.resultCount}" else option.label
            ExpressiveFilterChip(
                selected = isSelected,
                onClick = { onSelect(if (isSelected) null else option.key) },
                selectionRole = Role.RadioButton,
                label = {
                    Text(
                        text = chipLabel,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = sourceKindIcon(option.key.kind),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                trailingIcon = if (option.hasIssue) {
                    {
                        Icon(
                            imageVector = MonicaIcons.Field.warning,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (isSelected) colors.onSecondaryContainer else colors.error,
                        )
                    }
                } else {
                    null
                },
                modifier = Modifier.testTag("desktop_quick_source_filter_${option.key.kind.name}"),
            )
        }
    }
}

@Composable
private fun QuickSearchResultRow(
    result: ProviderSearchResult,
    sourceLabel: String,
    selected: Boolean,
    compactLayout: Boolean,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val rowShape = vaultRowShape(selected)
    val (badgeContainer, badgeContent) = sourceKindBadgeColors(result.kind, selected)
    val titleColor = if (selected) colors.onSecondaryContainer else colors.onSurface
    val metaColor = if (selected) colors.onSecondaryContainer.copy(alpha = 0.82f) else colors.onSurfaceVariant
    val pillContainer = if (selected) {
        colors.surfaceContainerLowest.copy(alpha = 0.78f)
    } else {
        colors.surfaceContainerHigh
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .semantics { this.selected = selected }
            .rowAction(interactionSource = interactions, role = Role.Button, onClick = onOpen)
            .testTag("desktop_quick_result"),
        shape = rowShape,
        color = vaultRowColor(selected = selected, hovered = hovered),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .vaultSelectionMark(selected)
                .padding(
                    start = 16.dp,
                    end = 12.dp,
                    top = 10.dp,
                    bottom = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(if (compactLayout) 36.dp else 38.dp),
                shape = selectionBadgeShape(selected || hovered),
                color = badgeContainer,
                contentColor = badgeContent,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = sourceKindIcon(result.kind),
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val titleText = result.title.ifBlank { stringResource(Res.string.global_fill_unnamed) }
                if (compactLayout) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DesktopMetaPill(
                        label = sourceLabel,
                        icon = sourceKindIcon(result.kind),
                        containerColor = pillContainer,
                        contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        DesktopMetaPill(
                            label = sourceLabel,
                            icon = sourceKindIcon(result.kind),
                            containerColor = pillContainer,
                            contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                    }
                }

                val metadata = result.searchMetadata()
                if (metadata.isNotEmpty()) {
                    Text(metadata, style = MaterialTheme.typography.bodySmall, color = metaColor)
                }
                if (result.username.isNotBlank() || result.website.isNotBlank()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (result.username.isNotBlank()) {
                            QuickSearchMetaFragment(
                                icon = MonicaIcons.Field.account,
                                text = result.username,
                                color = metaColor,
                            )
                        }
                        if (result.website.isNotBlank()) {
                            QuickSearchMetaFragment(
                                icon = MonicaIcons.Field.website,
                                text = result.website,
                                color = metaColor,
                            )
                        }
                    }
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun QuickSearchMetaFragment(
    icon: ImageVector,
    text: String,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = color,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickSearchSourceIssueRow(
    source: ProviderSearchSource,
    localLabel: String,
    compactLayout: Boolean,
    palette: QuickSearchPalette,
) {
    val visual = rememberSourceIssueVisual(source.issue)
    val displayName = resolveSourceName(source.kind, source.name, localLabel)
    val kindName = sourceKindLabel(source.kind, localLabel)
    val showKindPill = !displayName.equals(kindName, ignoreCase = true)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("desktop_quick_source_${source.kind.name}"),
        shape = RoundedCornerShape(16.dp),
        color = visual.containerColor,
        contentColor = visual.contentColor,
        border = BorderStroke(1.dp, palette.subtleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(if (compactLayout) 34.dp else 36.dp),
                shape = CircleShape,
                color = visual.iconContainer,
                contentColor = visual.iconTint,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = visual.contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showKindPill) {
                        DesktopMetaPill(
                            label = kindName,
                            icon = sourceKindIcon(source.kind),
                            containerColor = visual.iconContainer.copy(alpha = 0.72f),
                            contentColor = visual.iconTint,
                        )
                    }
                }
                Text(
                    text = visual.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = visual.contentColor.copy(alpha = 0.90f),
                    softWrap = true,
                )
            }
        }
    }
}

@Composable
private fun QuickSearchEmptyState(compactLayout: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = if (compactLayout) 18.dp else 26.dp)
            .testTag("desktop_quick_empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = MaterialShapes.Cookie9Sided.toShape(),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = MonicaIcons.Action.search,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Text(
            text = stringResource(Res.string.providers_search_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            softWrap = true,
        )
    }
}

@Composable
private fun QuickSearchFooter(
    horizontalInset: Dp,
    compactLayout: Boolean,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = desktopHairlineColor())
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = horizontalInset,
                    vertical = if (compactLayout) 8.dp else 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Keyboard,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.credential_request_shortcuts),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun KeyEvent.hasAnyModifier(): Boolean =
    isCtrlPressed || isAltPressed || isMetaPressed || isShiftPressed

private fun KeyEvent.isPlainEnter(): Boolean =
    (key == Key.Enter || key == Key.NumPadEnter) && !hasAnyModifier()
