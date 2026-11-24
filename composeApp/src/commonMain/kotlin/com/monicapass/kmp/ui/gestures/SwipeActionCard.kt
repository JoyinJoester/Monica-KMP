package com.monicapass.kmp.ui.gestures

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** Original Monica swipe physics, with cancellation and current-callback gates shared by local lists. */
@Composable
internal fun SwipeActionCard(
    id: String,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowDelete: Boolean = true,
    deletionPending: Boolean = false,
    reduceAnimations: Boolean = false,
    shape: Shape = RoundedCornerShape(16.dp),
    content: @Composable () -> Unit,
) {
    var width by remember(id) { mutableFloatStateOf(0f) }
    var dragOffset by remember(id) { mutableFloatStateOf(0f) }
    val rebound = remember(id) { Animatable(0f) }
    var settling by remember(id) { mutableStateOf(false) }
    var settlingJob by remember(id) { mutableStateOf<Job?>(null) }
    var settlingRun by remember(id) { mutableIntStateOf(0) }
    var epoch by remember(id) { mutableIntStateOf(0) }
    var active by remember(id) { mutableStateOf(true) }
    val latestSelect by rememberUpdatedState(onSelect)
    val latestDelete by rememberUpdatedState(onDelete)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestAllowDelete by rememberUpdatedState(allowDelete)
    val latestPending by rememberUpdatedState(deletionPending)
    val latestReduce by rememberUpdatedState(reduceAnimations)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val springSpec = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium, visibilityThreshold = .2f)
    val quickSpringSpec = spring<Float>(Spring.DampingRatioLowBouncy, Spring.StiffnessHigh, visibilityThreshold = .2f)

    fun settle(released: Boolean) {
        val position = dragOffset + rebound.value
        val requestedEpoch = epoch
        val requestedRun = ++settlingRun
        settlingJob?.cancel()
        settling = true
        settlingJob = scope.launch {
            try {
                rebound.snapTo(position)
                dragOffset = 0f
                fun current() = active && latestEnabled && epoch == requestedEpoch
                suspend fun move(target: Float, spec: AnimationSpec<Float>) {
                    if (latestReduce) rebound.snapTo(target) else rebound.animateTo(target, spec)
                }
                when {
                    released && current() && latestAllowDelete && position < -(if (width > 0f) width * .2f else 60f) -> {
                        latestDelete()
                        move(-width, tween(300, easing = FastOutSlowInEasing))
                        if (!latestPending || !current()) move(0f, springSpec)
                    }
                    released && current() && position > (if (width > 0f) width * .2f else 60f) -> {
                        move(0f, springSpec)
                        if (current()) latestSelect()
                    }
                    else -> move(0f, quickSpringSpec)
                }
            } finally { if (requestedRun == settlingRun) settling = false }
        }
    }

    DisposableEffect(id) { onDispose { active = false; epoch++ } }
    LaunchedEffect(enabled, allowDelete) {
        epoch++
        if (!enabled || (!allowDelete && dragOffset + rebound.value < 0f)) settle(false)
    }
    LaunchedEffect(deletionPending) {
        if (!deletionPending && dragOffset + rebound.value < 0f) settle(false)
    }
    val offset = dragOffset + rebound.value
    val threshold = if (width > 0f) width * .2f else 60f
    val alpha = (abs(offset) / threshold).coerceIn(0f, 1f)
    val scale = .8f + (abs(offset) / threshold).coerceIn(0f, 1.2f) * .4f
    Box(modifier.fillMaxWidth().clip(shape).onSizeChanged { width = it.width.toFloat() }.testTag("swipe_container_$id")) {
        if (offset != 0f && (offset > 0f || allowDelete)) {
            val right = offset > 0f
            Surface(Modifier.matchParentSize().testTag("swipe_action_$id"), shape = shape,
                color = (if (right) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer).copy(alpha = alpha)) {
                Box(contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd) {
                    Row(Modifier.padding(horizontal = 24.dp).graphicsLayer {
                        translationX = (offset * .3f).coerceIn(-40f, 40f)
                        this.alpha = alpha
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val tint = if (right) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                        Icon(if (right) Icons.Default.CheckCircle else Icons.Default.Delete, null, tint = tint,
                            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale })
                        Text(stringResource(if (right) Res.string.swipe_action_select else Res.string.swipe_action_delete),
                            style = MaterialTheme.typography.labelLarge, color = tint)
                    }
                }
            }
        }
        if (offset > 0f) Surface(Modifier.matchParentSize().graphicsLayer {
            translationX = offset
            this.alpha = (offset / threshold).coerceIn(0f, .6f)
        }, shape = shape, color = MaterialTheme.colorScheme.primaryContainer) { }
        Box(Modifier.fillMaxWidth().graphicsLayer {
            translationX = offset
            shadowElevation = (abs(offset) / 100f).coerceIn(0f, 8f)
            this.shape = shape
            clip = true
        }.testTag("swipe_foreground_$id").pointerInput(id, enabled, allowDelete) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (settling || latestPending) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                var locked = false
                var released = false
                var crossed = false
                try {
                    while (!locked) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!change.pressed || change.isConsumed) return@awaitEachGesture
                        val delta = change.position - down.position
                        if (abs(delta.y) > slop && abs(delta.y) > abs(delta.x) * .8f) return@awaitEachGesture
                        if (abs(delta.x) > slop * 1.35f && abs(delta.x) > abs(delta.y) * 1.5f) {
                            // Own horizontal drags even when their action is disabled. Otherwise
                            // the card's click detector can treat a disabled left swipe as a tap.
                            locked = true
                            change.consume()
                        }
                    }
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        // Platform cancellation is delivered as an already-consumed up event.
                        // It must rebound without committing selection or deletion.
                        if (change.isConsumed) break
                        if (!change.pressed) { released = true; break }
                        val amount = change.positionChange().x
                        if (amount != 0f) change.consume()
                        val resistance = when { abs(dragOffset) > 300f -> .1f; abs(dragOffset) > 240f -> .5f; else -> 1f }
                        dragOffset = (dragOffset + amount * resistance).coerceIn(if (allowDelete) -360f else 0f, 360f)
                        val nowCrossed = abs(dragOffset) > width * .2f
                        if (nowCrossed && !crossed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        crossed = nowCrossed
                    }
                } finally {
                    if (locked && active) settle(released)
                }
            }
        }) { content() }
    }
}
