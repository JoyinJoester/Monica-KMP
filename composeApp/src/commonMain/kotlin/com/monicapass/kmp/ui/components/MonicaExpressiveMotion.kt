@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.monicapass.kmp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.monicapass.kmp.ui.materialMotionEnabled
import kotlin.math.roundToInt

internal const val MONICA_EXPANSION_SPATIAL_STIFFNESS = 410f
internal const val MONICA_EXPANSION_EXPRESSIVE_STIFFNESS = 420f
internal const val MONICA_EXPANSION_EXPRESSIVE_DAMPING = 0.78f
internal const val MONICA_EXPANSION_VISIBILITY_THRESHOLD = 0.001f

/** Keep a single, top-anchored resize on the persistent parent. Removed children leave immediately. */
@Composable
internal fun Modifier.monicaContentSizeMotion(reduceAnimations: Boolean = false): Modifier {
    if (reduceAnimations || !materialMotionEnabled()) return this
    return animateContentSize(
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = MONICA_EXPANSION_SPATIAL_STIFFNESS,
        ),
        alignment = Alignment.TopStart,
    )
}

/**
 * Reusable [Shape] backed by `androidx.graphics.shapes.Morph` + official [MaterialShapes].
 * Scales the normalized polygon uniformly to fit [Size] and centers its visual bounds.
 */
internal class MorphPolygonShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = morph.toPath(progress.coerceIn(0f, 1f))
        val side = minOf(size.width, size.height)
        if (side > 0f) {
            path.transform(Matrix().apply { scale(side, side) })
            path.translate(size.center - path.getBounds().center)
        }
        return Outline.Generic(path)
    }
}

// Share polygon mappings across visible rows. Only progress belongs to each row.
private val selectedBadgeMorph by lazy { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
private val groupedBadgeMorph by lazy { Morph(MaterialShapes.Clover4Leaf, MaterialShapes.Cookie9Sided) }

@Composable
internal fun selectionBadgeShape(active: Boolean, grouped: Boolean = false): Shape {
    val idle = if (grouped) MaterialShapes.Clover4Leaf else MaterialShapes.Circle
    val rest = idle.toShape()
    val selected = MaterialShapes.Cookie9Sided.toShape()
    if (!materialMotionEnabled()) return if (active) selected else rest
    val progress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "selectionBadge",
    )
    return when {
        progress <= 0f -> rest
        progress >= 1f -> selected
        else -> MorphPolygonShape(if (grouped) groupedBadgeMorph else selectedBadgeMorph, progress)
    }
}

/**
 * Dual-clock Material 3 Expressive expansion state:
 * - [spatialProgress]: critically damped (`dampingRatio = 1.0f`, `stiffness = 410f`) for measured
 *   height reveal, card push, and corner radius without overshoot jitter.
 * - [expressiveProgress]: subtly cushioned expressive spring (`dampingRatio = 0.78f`, `stiffness = 420f`)
 *   for polygon morphing, medallion rotation, and toggle spin.
 */
@Stable
internal class MonicaExpansionClock(
    val enabled: Boolean,
    val targetExpanded: Boolean,
    private val spatialState: State<Float>,
    private val expressiveState: State<Float>,
    private val visibility: MutableTransitionState<Boolean>,
) {
    fun spatialProgress(): Float =
        if (enabled) spatialState.value.coerceIn(0f, 1f) else if (targetExpanded) 1f else 0f

    fun expressiveProgress(): Float =
        if (enabled) expressiveState.value else if (targetExpanded) 1f else 0f

    val retainsBody: Boolean
        get() = if (enabled) {
            visibility.currentState || visibility.targetState || !visibility.isIdle
        } else {
            targetExpanded
        }

    val isMoving: Boolean
        get() = enabled && !visibility.isIdle
}

@Composable
internal fun rememberMonicaExpansionClock(
    expanded: Boolean,
    reduceAnimations: Boolean = false,
): MonicaExpansionClock {
    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    val visibility = remember(motionEnabled) { MutableTransitionState(expanded) }
    visibility.targetState = expanded
    val transition = rememberTransition(visibility, label = "monicaExpansionClock")

    val spatial = transition.animateFloat(
        transitionSpec = {
            if (!motionEnabled) snap()
            else spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = MONICA_EXPANSION_SPATIAL_STIFFNESS,
                visibilityThreshold = MONICA_EXPANSION_VISIBILITY_THRESHOLD,
            )
        },
        label = "monicaSpatialProgress",
    ) { open -> if (open) 1f else 0f }

    val expressive = transition.animateFloat(
        transitionSpec = {
            if (!motionEnabled) snap()
            else spring(
                dampingRatio = MONICA_EXPANSION_EXPRESSIVE_DAMPING,
                stiffness = MONICA_EXPANSION_EXPRESSIVE_STIFFNESS,
                visibilityThreshold = MONICA_EXPANSION_VISIBILITY_THRESHOLD,
            )
        },
        label = "monicaExpressiveProgress",
    ) { open -> if (open) 1f else 0f }

    return remember(motionEnabled, expanded, spatial, expressive, visibility) {
        MonicaExpansionClock(
            enabled = motionEnabled,
            targetExpanded = expanded,
            spatialState = spatial,
            expressiveState = expressive,
            visibility = visibility,
        )
    }
}

/**
 * Single-driver measured height reveal. Never nests `animateContentSize` with `AnimatedVisibility`,
 * blocks pointer/semantics while collapsing, and reverses smoothly from live position and velocity.
 */
@Composable
internal fun MonicaExpandableBody(
    clock: MonicaExpansionClock,
    modifier: Modifier = Modifier,
    interactive: Boolean = clock.targetExpanded,
    slideOffset: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    if (!clock.retainsBody) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bodyModifier = if (interactive) {
        Modifier.fillMaxWidth()
    } else {
        Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {}
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    }
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds(),
        content = { Box(bodyModifier) { content() } },
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(
            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
        )
        val p = clock.spatialProgress()
        val height = constraints.constrainHeight((placeable.height * p).roundToInt())
        layout(constraints.constrainWidth(placeable.width), height) {
            val offsetY = (-slideOffset.toPx() * (1f - p)).roundToInt()
            placeable.placeRelativeWithLayer(0, offsetY) {
                val eased = monicaSmoothstep(0.06f, 0.78f, p)
                alpha = eased
                val scale = 0.97f + 0.03f * p
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

/**
 * Single-driver height reveal for inline validation errors and transient callouts so centered
 * dialogs and forms expand continuously without outer-container jumpiness.
 */
@Composable
internal fun MonicaSmoothHeightReveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    var retained by remember { mutableStateOf(visible) }
    if (visible) retained = true
    val fraction = remember(motionEnabled) { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible, motionEnabled) {
        val target = if (visible) 1f else 0f
        if (motionEnabled) {
            fraction.animateTo(
                targetValue = target,
                animationSpec = tween(
                    durationMillis = if (visible) 320 else 240,
                    easing = CubicBezierEasing(0.35f, 0f, 0.3f, 1f),
                ),
            )
        } else {
            fraction.snapTo(target)
        }
        if (!visible) retained = false
    }
    if (!retained) return
    Layout(
        content = content,
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .graphicsLayer {
                alpha = if (motionEnabled) fraction.value.coerceIn(0f, 1f) else if (visible) 1f else 0f
            },
    ) { measurables, constraints ->
        val placeables = measurables.map {
            it.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        }
        val naturalHeight = placeables.maxOfOrNull { it.height } ?: 0
        val p = if (motionEnabled) fraction.value.coerceIn(0f, 1f) else if (visible) 1f else 0f
        val currentHeight = constraints.constrainHeight((naturalHeight * p).roundToInt())
        layout(constraints.maxWidth, currentHeight) {
            placeables.forEach { it.placeRelative(0, 0) }
        }
    }
}

/**
 * Expressive geometric medallion backed by official [MaterialShapes] + [Morph].
 * Morphs smoothly between [idlePolygon] and [activePolygon], transitions container/content colors,
 * and switches to [MonicaLoadingIndicator] when [busy] is true.
 */
@Composable
internal fun MonicaMorphingMedallion(
    icon: ImageVector,
    active: Boolean,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    idlePolygon: RoundedPolygon = MaterialShapes.Circle,
    activePolygon: RoundedPolygon = MaterialShapes.Cookie7Sided,
    busy: Boolean = false,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp,
    rotationDegrees: Float = 16f,
    reduceAnimations: Boolean = false,
    idleContent: (@Composable () -> Unit)? = null,
) {
    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    val motion = MaterialTheme.motionScheme
    val colorSpec: AnimationSpec<Color> = if (motionEnabled) motion.fastEffectsSpec() else snap()
    val morphProgress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (motionEnabled) {
            spring(
                dampingRatio = MONICA_EXPANSION_EXPRESSIVE_DAMPING,
                stiffness = MONICA_EXPANSION_EXPRESSIVE_STIFFNESS,
            )
        } else {
            snap()
        },
        label = "monicaMedallionMorph",
    )
    val animatedContainer by animateColorAsState(containerColor, colorSpec, label = "monicaMedallionBg")
    val animatedContent by animateColorAsState(contentColor, colorSpec, label = "monicaMedallionFg")
    val morph = remember(idlePolygon, activePolygon) {
        if (idlePolygon === activePolygon) null else Morph(idlePolygon, activePolygon)
    }
    val staticShape = idlePolygon.toShape()
    val dirSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val raw = if (motionEnabled) morphProgress else if (active) 1f else 0f
                val clamped = raw.coerceIn(0f, 1f)
                val scale = monicaLerp(0.95f, 1f, clamped)
                scaleX = scale
                scaleY = scale
                rotationZ = rotationDegrees * raw * dirSign
                shape = if (morph != null) MorphPolygonShape(morph, clamped) else staticShape
                clip = true
            }
            .background(if (motionEnabled) animatedContainer else containerColor),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            MonicaLoadingIndicator(
                modifier = Modifier.size(iconSize + 4.dp),
                color = if (motionEnabled) animatedContent else contentColor,
            )
        } else if (!active && idleContent != null) {
            idleContent()
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (motionEnabled) animatedContent else contentColor,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * M3 Expressive disclosure toggle button with continuous 360-degree spin, container bloom,
 * and single-path chevron morph driven by [MonicaExpansionClock].
 */
@Composable
internal fun MonicaExpressiveToggleButton(
    expanded: Boolean,
    clock: MonicaExpansionClock,
    contentDescriptionText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val restContainer = colors.surfaceContainerHighest.copy(alpha = 0.6f)
    val expandedContainer = colors.secondaryContainer
    val collapsedTint = colors.onSurfaceVariant
    val expandedTint = colors.onSecondaryContainer
    val dirSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val chevron = remember { Path() }

    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .size(32.dp)
                .graphicsLayer {
                    val spatial = clock.spatialProgress()
                    val spin = clock.expressiveProgress()
                    rotationZ = 360f * spin * dirSign
                    val scale = monicaLerp(1f, 30f / 32f, spatial)
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            val spatial = clock.spatialProgress()
            val spin = clock.expressiveProgress().coerceIn(0f, 1f)
            val containerBlend = monicaSmoothstep(0.04f, 0.72f, spatial)
            val cornerFraction = monicaLerp(0.34f, 0.50f, spatial)
            val radius = size.minDimension * cornerFraction
            drawRoundRect(
                color = lerp(restContainer, expandedContainer, containerBlend),
                cornerRadius = CornerRadius(radius, radius),
            )
            val morph = monicaSmoothstep(0.16f, 0.84f, spin)
            val halfWidth = monicaLerp(5.4f, 4.9f, spatial).dp.toPx()
            val bend = halfWidth * 0.52f * (1f - 2f * morph)
            chevron.reset()
            chevron.moveTo(center.x - halfWidth, center.y - bend)
            chevron.lineTo(center.x, center.y + bend)
            chevron.lineTo(center.x + halfWidth, center.y - bend)
            drawPath(
                path = chevron,
                color = lerp(collapsedTint, expandedTint, spatial),
                style = Stroke(
                    width = monicaLerp(2.0f, 1.9f, spatial).dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

/**
 * Connected-group outer-large / inner-small corner shape with tactile press/hover morphing.
 */
@Composable
internal fun rememberConnectedRowShape(
    index: Int,
    count: Int,
    interactionSource: InteractionSource,
    selected: Boolean = false,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
    pressedRadius: Dp = 14.dp,
    selectedRadius: Dp = 20.dp,
    reduceAnimations: Boolean = false,
): RoundedCornerShape {
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    val isFirst = index == 0
    val isLast = index == count - 1

    val baseTop = if (isFirst) outerRadius else innerRadius
    val baseBottom = if (isLast) outerRadius else innerRadius
    val targetTop = when {
        pressed -> pressedRadius
        selected -> selectedRadius
        hovered && !isFirst -> (innerRadius + 4.dp)
        else -> baseTop
    }
    val targetBottom = when {
        pressed -> pressedRadius
        selected -> selectedRadius
        hovered && !isLast -> (innerRadius + 4.dp)
        else -> baseBottom
    }
    if (!motionEnabled) {
        return RoundedCornerShape(
            topStart = targetTop,
            topEnd = targetTop,
            bottomStart = targetBottom,
            bottomEnd = targetBottom,
        )
    }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val top by animateDpAsState(targetTop, spec, label = "connectedRowTopRadius")
    val bottom by animateDpAsState(targetBottom, spec, label = "connectedRowBottomRadius")
    return RoundedCornerShape(
        topStart = top.coerceAtLeast(0.dp),
        topEnd = top.coerceAtLeast(0.dp),
        bottomStart = bottom.coerceAtLeast(0.dp),
        bottomEnd = bottom.coerceAtLeast(0.dp),
    )
}

/**
 * Equal-width/equal-height action button bar that adapts cleanly between horizontal side-by-side
 * and stacked vertical layouts for narrow panes or large font scales.
 */
@Composable
internal fun MonicaEqualActionButtons(
    stacked: Boolean,
    spacing: Dp = 10.dp,
    minButtonHeight: Dp = 46.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth.coerceAtLeast(0)
        val spacingPx = spacing.roundToPx()
        val minHeightPx = minButtonHeight.roundToPx()
        if (measurables.isEmpty()) return@Layout layout(width, 0) {}
        if (stacked || measurables.size == 1) {
            val tallest = measurables.maxOf { it.maxIntrinsicHeight(width) }
            val targetHeight = maxOf(minHeightPx, tallest)
            val childConstraints = Constraints(
                minWidth = width,
                maxWidth = width,
                minHeight = targetHeight,
                maxHeight = Constraints.Infinity,
            )
            val placeables = measurables.map { it.measure(childConstraints) }
            val totalHeight = placeables.sumOf { it.height } +
                spacingPx * (placeables.size - 1).coerceAtLeast(0)
            layout(width, constraints.constrainHeight(totalHeight)) {
                var y = 0
                placeables.forEachIndexed { index, placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height
                    if (index < placeables.lastIndex) y += spacingPx
                }
            }
        } else {
            val count = measurables.size
            val slotWidth = ((width - spacingPx * (count - 1)) / count).coerceAtLeast(0)
            val tallest = measurables.maxOf { it.maxIntrinsicHeight(slotWidth) }
            val targetHeight = maxOf(minHeightPx, tallest)
            val childConstraints = Constraints(
                minWidth = slotWidth,
                maxWidth = slotWidth,
                minHeight = targetHeight,
                maxHeight = Constraints.Infinity,
            )
            val placeables = measurables.map { it.measure(childConstraints) }
            val rowHeight = placeables.maxOf { it.height }
            layout(width, constraints.constrainHeight(rowHeight)) {
                var x = 0
                placeables.forEachIndexed { index, placeable ->
                    placeable.placeRelative(x, 0)
                    x += slotWidth
                    if (index < placeables.lastIndex) x += spacingPx
                }
            }
        }
    }
}

/**
 * Horizontal damped error shake for failed password/verification attempts.
 * Respects [materialMotionEnabled] and settles instantly to 0 when reduced motion is enabled.
 */
@Composable
internal fun rememberErrorShakeOffset(
    shakeTrigger: Int,
    reduceAnimations: Boolean = false,
): State<Float> {
    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    val offset = remember { Animatable(0f) }
    LaunchedEffect(shakeTrigger, motionEnabled) {
        if (shakeTrigger <= 0 || !motionEnabled) {
            offset.snapTo(0f)
            return@LaunchedEffect
        }
        val peaks = listOf(-10f, 10f, -7f, 6f, -3f, 0f)
        for (peak in peaks) {
            offset.animateTo(peak, animationSpec = tween(durationMillis = 42))
        }
    }
    return offset.asState()
}

internal fun monicaLerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun monicaSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
