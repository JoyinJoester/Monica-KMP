package com.monicapass.kmp.ui.components

import com.monicapass.kmp.ui.platform.PlatformBackHandler
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.ui.graphics.graphicsLayer
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.*

internal fun initialSearchTextFieldValue(searchQuery: String): TextFieldValue =
    TextFieldValue(
        text = searchQuery,
        selection = TextRange(searchQuery.length)
    )

internal fun reconcileSearchTextFieldValue(
    currentValue: TextFieldValue,
    searchQuery: String
): TextFieldValue = if (currentValue.text == searchQuery) {
    currentValue
} else {
    initialSearchTextFieldValue(searchQuery)
}

/**
 * M3E 风格的顶部标题栏
 * 支持大标题和集成的搜索展开动画
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpressiveTopBar(
    title: String,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchExpanded: Boolean,
    onSearchExpandedChange: (Boolean) -> Unit,
    searchHint: String? = null,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable (() -> Unit)? = null,
    onActionPillBoundsChanged: ((Rect) -> Unit)? = null,
    collapsedTitleEndPadding: Dp = 180.dp,
    searchBackEnabled: Boolean = true,
    pinnedSearch: Boolean = false,
    onSearchSubmit: (() -> Unit)? = null,
    searchSubmitLabel: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val startupSearchRequest = LocalStartupSearchRequest.current
    val startupWindowFocused = LocalWindowInfo.current.isWindowFocused
    val expandStartupSearch by rememberUpdatedState(onSearchExpandedChange)
    LaunchedEffect(startupSearchRequest, startupWindowFocused) {
        if (startupWindowFocused && startupSearchRequest?.invoke() == true) expandStartupSearch(true)
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var closeRequested by remember(searchExpanded) { mutableStateOf(false) }
    var shortcutFocusRequest by remember { mutableIntStateOf(0) }
    RegisterDesktopCommand(DesktopCommand.SEARCH) {
        onSearchExpandedChange(true)
        shortcutFocusRequest++
    }

    fun closeSearch() {
        if (!searchExpanded || closeRequested) return
        closeRequested = true
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
        onSearchQueryChange("")
        onSearchExpandedChange(false)
    }

    // Hiding the IME leaves the query and results available. A subsequent Back exits search.
    // A page can give selection priority while keeping the query and results visible.
    PlatformBackHandler(enabled = searchExpanded && windowFocused && searchBackEnabled) {
        if (imeVisible) {
            keyboardController?.hide()
        } else {
            closeSearch()
        }
    }
    val searchInteractionSource = remember { MutableInteractionSource() }
    var searchFieldValueState by remember {
        mutableStateOf(initialSearchTextFieldValue(searchQuery))
    }
    val searchFieldValue = reconcileSearchTextFieldValue(searchFieldValueState, searchQuery)
    val resolvedSearchHint = searchHint ?: stringResource(Res.string.topbar_search_hint)

    SideEffect {
        if (searchFieldValueState != searchFieldValue) {
            searchFieldValueState = searchFieldValue
        }
    }

    LaunchedEffect(searchInteractionSource, searchExpanded) {
        searchInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }

    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .background(colors.surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val totalWidth = maxWidth + 32.dp
            val wideSearch = !pinnedSearch && totalWidth >= 840.dp
            val searchWidth = if (wideSearch) (totalWidth / 2) - 16.dp else maxWidth
            if (!pinnedSearch && (!searchExpanded || wideSearch)) {
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(end = if (searchExpanded) searchWidth + 16.dp else 148.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    navigationIcon?.invoke()
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Surface(
                    modifier = Modifier
                        .then(if (pinnedSearch || searchExpanded) Modifier.width(searchWidth).heightIn(min = 44.dp) else Modifier.heightIn(min = 42.dp))
                        .testTag("topbar-action-pill")
                        .onGloballyPositioned {
                            onActionPillBoundsChanged?.invoke(it.boundsInWindow())
                        },
                    shape = CircleShape,
                    color = if (searchExpanded) colors.secondaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (searchExpanded) colors.onSecondaryContainer else colors.onSurfaceVariant,
                ) {
                    if (pinnedSearch || searchExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (pinnedSearch) DesktopTooltip(resolvedSearchHint) {
                                Icon(Icons.Default.Search, resolvedSearchHint, Modifier.size(18.dp), tint = colors.primary)
                            } else Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = colors.primary)
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = if (pinnedSearch) stringResource(Res.string.search) else resolvedSearchHint,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                                    )
                                }
                                BasicTextField(
                                    value = searchFieldValue,
                                    onValueChange = { value ->
                                        searchFieldValueState = value
                                        if (pinnedSearch && !searchExpanded) onSearchExpandedChange(true)
                                        if (value.text != searchQuery) onSearchQueryChange(value.text)
                                    },
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { onSearchSubmit?.invoke() },
                                        onDone = { onSearchSubmit?.invoke() },
                                    ),
                                    interactionSource = searchInteractionSource,
                                    cursorBrush = SolidColor(colors.primary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .testTag("topbar-search-input"),
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (onSearchSubmit != null) {
                                    val submitLabel = searchSubmitLabel ?: stringResource(Res.string.search)
                                    DesktopTooltip(submitLabel) {
                                        IconButton(onSearchSubmit, Modifier.size(36.dp).testTag("topbar-search-submit")) {
                                            Icon(Icons.Default.Search, submitLabel, Modifier.size(18.dp))
                                        }
                                    }
                                }
                                if (searchQuery.isNotEmpty()) {
                                    DesktopTooltip(stringResource(Res.string.clear_search)) {
                                        IconButton({ onSearchQueryChange("") }, Modifier.size(36.dp)) {
                                            Icon(Icons.Default.Clear, stringResource(Res.string.clear_search), Modifier.size(18.dp))
                                        }
                                    }
                                }
                                if (pinnedSearch) actions() else DesktopTooltip(stringResource(Res.string.topbar_close_search)) {
                                    IconButton(::closeSearch, Modifier.size(36.dp)) {
                                        Icon(Icons.Default.ArrowForward, stringResource(Res.string.topbar_close_search), Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        LaunchedEffect(shortcutFocusRequest, searchExpanded) { if (searchExpanded) focusRequester.requestFocus() }
                    } else {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            content = actions,
                        )
                    }
                }
            }
        }
        return
    }

    val isLongTitle = title.length > 10
    val titleStyle = when {
        title.length > 18 -> MaterialTheme.typography.bodyLarge
        isLongTitle -> MaterialTheme.typography.titleMedium
        else -> if (isDesktopUi) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge
    }
    val horizontalInset = if (isDesktopUi) 20.dp else 24.dp
    val verticalInset = if (isDesktopUi) 12.dp else 16.dp
    val minBarHeight = if (isDesktopUi) 72.dp else 88.dp
    val pillHeight = if (isDesktopUi) 48.dp else 56.dp
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minBarHeight)
            .padding(horizontal = horizontalInset, vertical = verticalInset),
        contentAlignment = Alignment.Center
    ) {
        val wideSearch = isDesktopUi && maxWidth + horizontalInset * 2 >= 840.dp
        val searchWidth = if (wideSearch) maxWidth / 2 else maxWidth
        val pillReserve = when {
            !searchExpanded -> collapsedTitleEndPadding
            wideSearch -> searchWidth + 16.dp
            else -> 0.dp
        }
        val fadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val sizeSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        val titleAlpha by animateFloatAsState(
            targetValue = if (searchExpanded && !wideSearch) 0f else 1f,
            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "TitleAlpha"
        )
        // 1. 标题区 (在左侧，始终占位，只改变透明度)
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer { alpha = titleAlpha }
                .padding(end = pillReserve),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            navigationIcon?.invoke()

            Text(
                text = title,
                style = titleStyle,
                fontWeight = FontWeight.Bold,
                color = if (isDesktopUi) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = if (isLongTitle) 2 else 1,
                overflow = TextOverflow.Clip
            )
        }

        // 2. 搜索/操作胶囊 (在右侧，覆盖在标题之上)
        // 使用 Box + CenterEnd 确保严格的右锚定
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd
        ) {
            Surface(

                modifier = Modifier

                    .height(pillHeight)
                    .testTag("topbar-action-pill")
                    .onGloballyPositioned { coordinates ->
                        onActionPillBoundsChanged?.invoke(coordinates.boundsInWindow())
                    }
                    // 添加左滑展开/右滑关闭手势
                    .pointerInput(searchExpanded) {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onDragEnd = { totalDrag = 0f },
                            onDragCancel = { totalDrag = 0f }
                        ) { change, dragAmount ->
                            totalDrag += dragAmount
                            // 阈值设为 40px，避免过于灵敏
                            val threshold = 40f

                            if (!searchExpanded && totalDrag < -threshold) {
                                change.consume()
                                onSearchExpandedChange(true)
                                totalDrag = 0f
                            } else if (searchExpanded && totalDrag > threshold) {
                                change.consume()
                                closeSearch()
                                totalDrag = 0f
                            }
                        }
                    },
                shape = RoundedCornerShape(50),
                color = if (isDesktopUi) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (isDesktopUi) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp
            ) {
                // 内容切换
                AnimatedContent(
                    targetState = searchExpanded,
                    transitionSpec = {
                        fadeIn(animationSpec = fadeSpec)
                            .togetherWith(fadeOut(animationSpec = fadeSpec))
                            .using(
                                SizeTransform(
                                    clip = false,
                                    sizeAnimationSpec = { _, _ ->
                                        sizeSpec
                                    }
                                )
                            )
                    },
                    label = "PillContent"
                ) { expanded ->
                    if (expanded) {
                        // 展开状态：搜索框
                        Row(
                            modifier = Modifier
                                .width(searchWidth)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 搜索输入框 (现在在左侧)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 16.dp), // 增加左侧边距以平衡视觉
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = resolvedSearchHint,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                }
                                BasicTextField(
                                    value = searchFieldValue,
                                    onValueChange = { newValue ->
                                        searchFieldValueState = newValue
                                        if (newValue.text != searchQuery) {
                                            onSearchQueryChange(newValue.text)
                                        }
                                    },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            keyboardController?.hide()
                                            onSearchSubmit?.invoke()
                                        },
                                        onSearch = {
                                            keyboardController?.hide()
                                            onSearchSubmit?.invoke()
                                        },
                                    ),
                                    interactionSource = searchInteractionSource,
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                                        .testTag("topbar-search-input")
                                )
                            }

                            // 按钮区域 (现在在右侧)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (onSearchSubmit != null) {
                                    val submitLabel = searchSubmitLabel ?: stringResource(Res.string.search)
                                    DesktopTooltip(submitLabel) {
                                        IconButton(onClick = onSearchSubmit, modifier = Modifier.testTag("topbar-search-submit")) {
                                            Icon(Icons.Default.Search, submitLabel)
                                        }
                                    }
                                }
                                if (searchQuery.isNotEmpty()) {
                                    DesktopTooltip(stringResource(Res.string.clear_search)) {
                                    IconButton(onClick = { onSearchQueryChange("") }) {
                                        Icon(
                                            Icons.Default.Clear,
                                            stringResource(Res.string.clear_search),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    }
                                }

                                DesktopTooltip(stringResource(Res.string.topbar_close_search)) {
                                IconButton(onClick = { closeSearch() }) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowForward, // 使用向右的箭头，表示收回方向
                                        contentDescription = stringResource(Res.string.topbar_close_search),
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                }
                            }
                        }

                         LaunchedEffect(shortcutFocusRequest) {
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        }
                    } else {
                        // 折叠状态：Action Buttons
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(0.dp) // 紧凑排列
                        ) {
                            actions()
                        }
                    }
                }
            }
        }
    }
}
