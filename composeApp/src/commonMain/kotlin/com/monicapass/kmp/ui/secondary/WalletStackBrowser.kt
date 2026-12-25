package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import com.monicapass.kmp.domain.VaultCardFaceDisplayMode
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultWalletStack
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A scene overlay keeps card scrolling independent from the list's pull/swipe actions. */
@Composable
internal fun WalletStackBrowser(
    stack: VaultWalletStack,
    cards: List<VaultSecureItem>,
    state: VaultAppState,
    originBounds: Rect?,
    initialCardId: String,
    animateEntrance: Boolean,
    onOpened: () -> Unit,
    onFocusedCardChanged: (String) -> Unit,
    onCollapseStart: (String) -> Unit,
    onRevealCover: () -> Unit,
    onDismiss: () -> Unit,
    onOpenCard: (VaultSecureItem) -> Unit,
    onManage: (() -> Unit)?,
    title: String? = null,
    reduceAnimations: Boolean = false,
    sourceName: (VaultSecureItem) -> String? = { null },
    loopEnabled: Boolean = false,
    cardFace: @Composable (VaultSecureItem, Modifier) -> Unit = { card, modifier -> WalletStackFace(card, state, modifier) },
) {
    if (cards.isEmpty()) return
    var layered by rememberSaveable(stack.id) { mutableStateOf(false) }
    val blend by animateFloatAsState(
        targetValue = if (layered) 1f else 0f,
        animationSpec = if (reduceAnimations) snap() else spring(dampingRatio = 1f, stiffness = 155f),
        label = "wallet_stack_mode_blend",
    )
    val looping = !layered && blend == 0f && loopEnabled && cards.size > 1
    val scope = rememberCoroutineScope()
    var position by rememberSaveable(stack.id) {
        mutableFloatStateOf(cards.indexOfFirst { it.id == initialCardId }.coerceAtLeast(0).toFloat())
    }
    var focusedCardId by rememberSaveable(stack.id) {
        mutableStateOf(cards[walletStackFocusIndex(position, cards.size, looping)].id)
    }
    var stepPx by remember { mutableFloatStateOf(1f) }
    var overflowPx by remember { mutableFloatStateOf(0f) }
    var deckShift by rememberSaveable(stack.id) { mutableFloatStateOf(0f) }
    var closing by remember(stack.id) { mutableStateOf(false) }
    var closingIndex by remember(stack.id) { mutableIntStateOf(-1) }
    val expansion = remember(stack.id) { Animatable(if (animateEntrance) 0f else 1f) }
    val focusIndex by remember(stack.id, cards.size, looping) {
        derivedStateOf { walletStackFocusIndex(position, cards.size, looping) }
    }
    val focusSlot by remember(stack.id, cards.size, looping) {
        derivedStateOf { if (looping) position.roundToInt() else focusIndex }
    }
    val visibleRange by remember(stack.id, cards.size, looping) {
        derivedStateOf { walletStackVisibleRange(position, cards.size, looping) }
    }
    val latestOnOpened by rememberUpdatedState(onOpened)
    val latestOnFocus by rememberUpdatedState(onFocusedCardChanged)
    val latestOnCollapse by rememberUpdatedState(onCollapseStart)
    val latestOnRevealCover by rememberUpdatedState(onRevealCover)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    fun scrollDeckTo(shift: Float) {
        if (overflowPx <= 0f) return
        deckShift = shift.coerceIn(0f, overflowPx)
        position = deckShift / overflowPx * cards.lastIndex
    }
    val scroll = rememberScrollableState { delta ->
        if (closing || cards.size <= 1) return@rememberScrollableState 0f
        if (layered) {
            val previous = deckShift
            scrollDeckTo(previous - delta)
            return@rememberScrollableState previous - deckShift
        }
        val old = position
        if (looping) {
            position = walletStackLoopPosition(old - delta / stepPx * WALLET_STACK_DRAG_RESISTANCE, cards.size)
            return@rememberScrollableState delta
        }
        val pullingPastEnd = old <= 0f && delta > 0f || old >= cards.lastIndex && delta < 0f
        val overpull = abs(old - old.coerceIn(0f, cards.lastIndex.toFloat()))
        val resistance = WALLET_STACK_DRAG_RESISTANCE *
            if (pullingPastEnd) 0.24f / (1f + overpull * 6f) else 1f
        position = (old - delta / stepPx * resistance).coerceIn(-0.2f, cards.lastIndex + 0.2f)
        (old - position) * stepPx / resistance
    }
    val settleSpring = remember {
        spring<Float>(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.0005f)
    }
    val fling = remember(stack.id, cards.lastIndex, looping, layered, reduceAnimations) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                if (closing) return 0f
                if (layered) {
                    if (overflowPx <= 0f) return 0f
                    val target = (deckShift - initialVelocity * 0.14f).coerceIn(0f, overflowPx)
                    if (reduceAnimations) scrollDeckTo(target)
                    else animate(deckShift, target, initialVelocity = -initialVelocity,
                        animationSpec = spring(dampingRatio = 1f, stiffness = 260f, visibilityThreshold = 0.5f)
                    ) { value, _ -> scrollDeckTo(value) }
                    return 0f
                }
                val velocity = walletStackReleaseVelocity(initialVelocity, stepPx)
                val target = walletStackSettleTarget(position, velocity, cards.lastIndex, looping)
                if (reduceAnimations) {
                    position = if (looping) walletStackLoopPosition(target, cards.size) else target
                    return 0f
                }
                // This animation remains inside scrollable's mutation, so a new drag or
                // collapse cancels it immediately. No second idle-time snap is scheduled.
                animate(position, target, initialVelocity = velocity, animationSpec = settleSpring) { value, _ ->
                    position = if (looping) walletStackLoopPosition(value, cards.size)
                    else value.coerceIn(-0.2f, cards.lastIndex + 0.2f)
                }
                return 0f
            }
        }
    }
    fun moveFocusBy(offset: Int, deck: WalletLayeredDeck, immediate: Boolean = false): Boolean {
        if (closing || cards.size <= 1) return false
        if (!looping && focusIndex + offset !in cards.indices) return false
        scope.launch {
            scroll.scroll {
                val target = if (looping) (position.roundToInt() + offset).toFloat()
                else (focusIndex + offset).coerceIn(0, cards.lastIndex).toFloat()
                val targetShift = if (layered) deck.targetShift(target.roundToInt()) else 0f
                if (reduceAnimations || immediate) {
                    position = if (looping) walletStackLoopPosition(target, cards.size) else target
                    deckShift = targetShift
                    return@scroll
                }
                val startShift = deckShift
                val startPosition = position
                animate(0f, 1f, animationSpec = settleSpring) { progress, _ ->
                    val value = lerp(startPosition, target, progress)
                    position = if (looping) walletStackLoopPosition(value, cards.size) else value
                    if (layered) deckShift = lerp(startShift, targetShift, progress)
                }
            }
        }
        return true
    }
    fun openCard(index: Int) {
        if (closing) return
        val card = cards[index]
        scope.launch {
            scroll.stopScroll(MutatePriority.PreventUserInput)
            if (closing) return@launch
            position = index.toFloat()
            focusedCardId = card.id
            latestOnFocus(card.id)
            onOpenCard(card)
        }
    }
    val requestCollapse: () -> Unit = {
        if (!closing) {
            closingIndex = focusIndex
            closing = true
            latestOnCollapse(cards[focusIndex].id)
            scope.launch {
                scroll.stopScroll(MutatePriority.PreventUserInput)
                expansion.animateTo(0f, tween(if (reduceAnimations) 0 else 360, easing = FastOutSlowInEasing))
                // Paint the real cover underneath the matching final animation frame before
                // removing the overlay. This avoids an empty or stale-cover frame.
                latestOnRevealCover()
                repeat(2) { withFrameNanos { } }
                latestOnDismiss()
            }
        }
    }

    LaunchedEffect(stack.id) {
        if (animateEntrance) expansion.animateTo(1f, tween(if (reduceAnimations) 0 else 420, easing = FastOutSlowInEasing))
        latestOnOpened()
    }
    val cardIds = remember(cards) { cards.map(VaultSecureItem::id) }
    LaunchedEffect(stack.id, cardIds, looping, layered) {
        scroll.stopScroll(MutatePriority.PreventUserInput)
        // Member changes and mode switches preserve the card, not its old numeric slot.
        val restoredIndex = cardIds.indexOf(focusedCardId).takeIf { it >= 0 } ?: focusIndex
        position = restoredIndex.toFloat()
        if (closing) closingIndex = restoredIndex
        snapshotFlow { focusIndex }.distinctUntilChanged().collect {
            focusedCardId = cards[it].id
            latestOnFocus(focusedCardId)
        }
    }
    val stackName = title ?: stringResource(Res.string.migration_wallet_wallet_stack_default_name)
    val nextLabel = stringResource(Res.string.migration_wallet_wallet_stack_next)
    val previousLabel = stringResource(Res.string.migration_wallet_wallet_stack_previous)
    WalletStackOverlay {
        // Keep early return/back presses inside the stack until its page is interactive.
        PlatformBackHandler(onBack = requestCollapse)
        val background = MaterialTheme.colorScheme.surface
        val density = LocalDensity.current
        val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
        var windowOffset by remember { mutableStateOf(Offset.Zero) }
        val browserFocus = remember { FocusRequester() }
        BoxWithConstraints(
            Modifier.fillMaxSize().testTag("wallet_stack_browser")
                .onGloballyPositioned { windowOffset = it.positionInWindow() }
                .semantics { paneTitle = stackName }
        ) {
            val showStyleIcons = density.fontScale <= 1.15f && maxWidth >= 480.dp
            val widthPx = with(density) { maxWidth.toPx() }
            val viewportTop = safeInsets.calculateTopPadding() + 88.dp
            val viewportBottom = maxHeight - safeInsets.calculateBottomPadding() - 116.dp
            val availableHeight = (viewportBottom - viewportTop).coerceAtLeast(80.dp)
            val cardWidth = minOf((maxWidth - 40.dp).coerceAtLeast(1.dp), 560.dp, availableHeight * (85.6f / 53.98f))
            val cardHeight = cardWidth / (85.6f / 53.98f)
            val cardWidthPx = with(density) { cardWidth.toPx() }
            val cardHeightPx = with(density) { cardHeight.toPx() }
            // Lay out artwork at the list cover's real size so text and shadows match
            // when the moving card returns to the list.
            // Layered headers are measured in screen dp, independent of the cover's width.
            val cover = originBounds?.takeIf { it.width > 0f && it.height > 0f }
            val artworkBounds = cover?.takeIf { !layered || closing }
            val faceWidth = with(density) { artworkBounds?.width?.toDp() ?: cardWidth }
            val faceHeight = with(density) { artworkBounds?.height?.toDp() ?: cardHeight }
            val faceWidthPx = with(density) { faceWidth.toPx() }
            val faceHeightPx = with(density) { faceHeight.toPx() }
            val centerY = with(density) { ((viewportTop + viewportBottom) / 2).toPx() }
            val source = cover?.translate(-windowOffset)
                ?: Rect((widthPx - cardWidthPx) / 2, centerY - cardHeightPx / 2,
                    (widthPx + cardWidthPx) / 2, centerY + cardHeightPx / 2)
            val deck = with(density) {
                WalletLayeredDeck(viewportTop.toPx(), viewportBottom.toPx(), cardHeightPx,
                    WalletLayeredHeaderHeight.toPx(), cards.lastIndex)
            }
            SideEffect {
                stepPx = (cardHeightPx * 0.9f).coerceAtLeast(1f)
                overflowPx = deck.overflow
            }
            LaunchedEffect(stack.id) { browserFocus.requestFocus() }
            LaunchedEffect(stack.id, deck, layered, cardIds) {
                if (layered) {
                    val index = cardIds.indexOf(focusedCardId).takeIf { it >= 0 } ?: focusIndex
                    deckShift = deck.targetShift(index)
                }
            }
            val deckRange by remember(stack.id, deck) { derivedStateOf { deck.visibleRange(deckShift) } }
            val slots = when {
                blend == 0f -> visibleRange
                blend == 1f -> deckRange
                else -> visibleRange.union(deckRange)
            }
            val interactive = !closing && expansion.value > 0.95f
            val anchorIndex = if (closingIndex >= 0) closingIndex.coerceAtMost(cards.lastIndex) else focusIndex
            val anchorSlot = walletStackNearestSlot(anchorIndex, focusSlot, cards.size, looping)

            Box(Modifier.fillMaxSize().graphicsLayer { alpha = expansion.value }.background(background))
            Box(
                Modifier.fillMaxSize().testTag("wallet_stack_scroll")
                    .focusRequester(browserFocus)
                    .onPreviewKeyEvent { event ->
                        if (!interactive || event.type != KeyEventType.KeyDown || event.isAltPressed ||
                            event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                        val page = if (layered) ((deck.bottom - deck.top) / deck.gap).toInt().coerceAtLeast(1) else 1
                        val offset = when (event.key) {
                            Key.DirectionUp -> -1
                            Key.DirectionDown -> 1
                            Key.MoveHome -> -focusIndex
                            Key.MoveEnd -> cards.lastIndex - focusIndex
                            Key.PageUp -> if (looping) -1 else -minOf(page, focusIndex)
                            Key.PageDown -> if (looping) 1 else minOf(page, cards.lastIndex - focusIndex)
                            Key.Escape -> {
                                requestCollapse()
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        browserFocus.requestFocus()
                        moveFocusBy(offset, deck, immediate = true)
                        true
                    }
                    .onKeyEvent { event ->
                        if (interactive && event.type == KeyEventType.KeyDown &&
                            !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
                            openCard(focusIndex)
                            true
                        } else false
                    }
                    .focusable()
                    .scrollable(scroll, Orientation.Vertical, flingBehavior = fling,
                        enabled = interactive && (!layered || deck.overflow > 0f))
                    .semantics {
                        verticalScrollAxisRange = ScrollAxisRange(
                            { if (looping) focusIndex.toFloat() else position.coerceIn(0f, cards.lastIndex.toFloat()) },
                            { cards.lastIndex.toFloat() }
                        )
                        customActions = listOf(
                            CustomAccessibilityAction(nextLabel) { moveFocusBy(1, deck) },
                            CustomAccessibilityAction(previousLabel) { moveFocusBy(-1, deck) }
                        )
                    }
            ) {
                // Only the neighbourhood is composed; transformations read scroll state during
                // drawing, so an entire wallet or all its bitmaps are never animated per frame.
                slots.forEach { slot ->
                    val index = if (looping) positiveWalletModulo(slot, cards.size) else slot
                    val card = cards[index]
                    val primarySlot = walletStackNearestSlot(index, anchorSlot, cards.size, looping)
                    // Preserve the real card's remembered artwork when loop coordinates wrap.
                    key(card.id, slot - primarySlot) {
                        val cardLabel = when (card.walletCardFace()?.displayMode) {
                            VaultCardFaceDisplayMode.HIDDEN, VaultCardFaceDisplayMode.CARD_NUMBER_ONLY ->
                                stringResource(Res.string.migration_wallet_wallet_stack_position, index + 1, cards.size)
                            else -> card.title
                        }
                        val compact = layered && !closing && index < cards.lastIndex
                        val cardZ = when {
                            layered -> slot + 1f
                            slot == anchorSlot -> 30f
                            else -> 20f - abs(slot - anchorSlot)
                        }
                        Box(
                            Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                                .size(faceWidth, if (compact) WalletLayeredHeaderHeight else faceHeight)
                                .zIndex(cardZ)
                                .graphicsLayer {
                                    val progress = expansion.value
                                    val travel = smoothStackProgress(progress / 0.65f)
                                    val spread = smoothStackProgress((progress - 0.32f) / 0.68f)
                                    val left = (widthPx - cardWidthPx) / 2f
                                    val anchor = deck.pose(anchorSlot, deckShift, left,
                                        walletStackPose(anchorSlot, position, cardWidthPx, cardHeightPx, widthPx, centerY), blend)
                                    val pose = deck.pose(slot, deckShift, left,
                                        walletStackPose(slot, position, cardWidthPx, cardHeightPx, widthPx, centerY), blend)
                                    val scale = lerp(source.width / cardWidthPx, anchor.scale, travel) +
                                        (pose.scale - anchor.scale) * spread
                                    scaleX = scale * cardWidthPx / faceWidthPx
                                    val sourceCorrection = (source.height / cardHeightPx - source.width / cardWidthPx) * (1f - travel)
                                    scaleY = (scale + sourceCorrection) * cardHeightPx / faceHeightPx
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    translationX = lerp(source.left, anchor.x, travel) + (pose.x - anchor.x) * spread
                                    val anchorY = lerp(source.top, anchor.y, travel)
                                    val classicY = anchorY + (pose.y - anchor.y) * spread
                                    if (slot > anchorSlot && blend > 0f) {
                                        // Slide the foreground headers away before returning the chosen cover.
                                        val slide = minOf(cardHeightPx * 0.45f, deck.gap * 2.5f)
                                        val layeredY = anchorY + (pose.y - anchor.y) + (1f - spread) * slide
                                        translationY = lerp(classicY, layeredY, blend)
                                        alpha = lerp(spread, smoothStackProgress((spread - 0.18f) / 0.82f), blend) * pose.alpha
                                    } else {
                                        translationY = classicY
                                        alpha = if (slot == anchorSlot) 1f else spread * pose.alpha
                                    }
                                }
                                .clickable(enabled = interactive) { openCard(index) }
                                .then(
                                    if (slot == primarySlot) Modifier.testTag("wallet_stack_card_${card.id}")
                                        .semantics(mergeDescendants = true) { contentDescription = cardLabel }
                                    // Small stacks repeat visually across the seam, but assistive
                                    // technology should still encounter each real card only once.
                                    else Modifier.clearAndSetSemantics { }
                                )
                        ) {
                            if (slot == anchorSlot) {
                                WalletStackBackplates(
                                    (cards.size - 1).coerceAtMost(3),
                                    Modifier.fillMaxSize().graphicsLayer {
                                        alpha = 1f - smoothStackProgress((expansion.value - 0.32f) / 0.68f)
                                    }
                                )
                            }
                            // Only the exposed header participates in hit testing and accessibility.
                            // The complete artwork still draws behind its neighbour's rounded corners.
                            CompositionLocalProvider(LocalWalletStackCompact provides compact) {
                                val artwork = if (compact) Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                                    .size(faceWidth, faceHeight) else Modifier.fillMaxSize()
                                cardFace(card, artwork)
                            }
                            // Wash the artwork while keeping an opaque card surface. Fading the
                            // entire card would let text from cards behind it show through.
                            Box(
                                Modifier.fillMaxSize().clip(WalletCardCornerShape).graphicsLayer {
                                    alpha = (abs(slot - position) * 0.15f).coerceIn(0f, 0.8f) *
                                        (1f - blend) *
                                        smoothStackProgress((expansion.value - 0.32f) / 0.68f)
                                }.background(background)
                            )
                        }
                    }
                }
            }

            Box(
                Modifier.fillMaxWidth().height(viewportTop + lerpDp(38.dp, 10.dp, blend)).align(Alignment.TopCenter)
                    .graphicsLayer { alpha = smoothStackProgress((expansion.value - 0.32f) / 0.68f) }
                    .background(Brush.verticalGradient(0f to background, 0.7f to background, 1f to Color.Transparent))
            )
            Box(
                Modifier.fillMaxWidth().height(maxHeight - viewportBottom + lerpDp(28.dp, 10.dp, blend)).align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = smoothStackProgress((expansion.value - 0.32f) / 0.68f) }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to background, 1f to background))
            )
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .padding(top = safeInsets.calculateTopPadding() + 12.dp, start = 20.dp,
                        end = if (onManage != null) 8.dp else 16.dp)
                    .graphicsLayer { alpha = smoothStackProgress((expansion.value - 0.32f) / 0.68f) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stackName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(Res.string.migration_wallet_wallet_stack_browse_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    sourceName(cards[focusIndex])?.let { source ->
                        Text(source, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                WalletStackStyleSwitcher(
                    layered = layered,
                    enabled = interactive,
                    showIcons = showStyleIcons,
                    onSelect = { target ->
                        if (interactive && layered != target) {
                            focusedCardId = cards[focusIndex].id
                            position = focusIndex.toFloat()
                            layered = target
                            browserFocus.requestFocus()
                        }
                    },
                )
                if (onManage != null) IconButton(onClick = onManage, enabled = !closing) {
                    Icon(Icons.Rounded.MoreVert, stringResource(Res.string.migration_wallet_wallet_stack_manage))
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp)
                    .graphicsLayer { alpha = smoothStackProgress((expansion.value - 0.32f) / 0.68f) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(Res.string.migration_wallet_wallet_stack_position, focusIndex + 1, cards.size),
                    modifier = Modifier.testTag("wallet_stack_position"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = requestCollapse,
                    enabled = !closing,
                    modifier = Modifier.heightIn(min = 52.dp).testTag("wallet_stack_collapse")
                ) {
                    Icon(Icons.Rounded.Layers, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(Res.string.migration_wallet_wallet_stack_collapse))
                }
            }
        }
    }
}
