package com.monicapass.kmp.platform

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.monicapass.kmp.extensions.LocalExtension
import com.monicapass.kmp.platform.globalfill.GlobalFillField
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.localDestinationItems
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal sealed interface WheelAction {
    data class Fill(val field: GlobalFillField? = null) : WheelAction
    data class Navigate(val destination: VaultDestination) : WheelAction
    data class Tool(val item: LocalExtension? = null) : WheelAction
    data object Search : WheelAction
    data object Lock : WheelAction
}

private data class Slice(
    val title: String,
    val icon: ImageVector,
    val action: WheelAction,
    val label: String = title,
    val children: List<Slice> = emptyList(),
    val tone: String? = null,
)

@Composable
private fun wheelItems(tools: List<LocalExtension>): List<Slice> {
    val fill = listOf(
        Slice(stringResource(Res.string.global_fill_username), MonicaIcons.Field.account, WheelAction.Fill(GlobalFillField.USERNAME)),
        Slice(stringResource(Res.string.global_fill_password), MonicaIcons.Field.key, WheelAction.Fill(GlobalFillField.PASSWORD)),
        Slice(stringResource(Res.string.global_fill_otp), MonicaIcons.Navigation.authenticator, WheelAction.Fill(GlobalFillField.OTP)),
    )
    val shortcuts = tools.map { tool ->
        val style = requireNotNull(tool.manifest.wheel)
        val icon = when (style.icon) {
            "edit" -> MonicaIcons.Action.edit
            "list" -> MonicaIcons.Action.list
            "link" -> MonicaIcons.Action.link
            "quote" -> MonicaIcons.Action.quote
            "favorite" -> MonicaIcons.Action.favorite
            else -> MonicaIcons.Action.code
        }
        Slice(tool.manifest.name, icon, WheelAction.Tool(tool), style.label, tone = style.tone)
    }
    val pages = localDestinationItems(listOf(VaultDestination.AUTHENTICATOR, VaultDestination.WALLET,
        VaultDestination.NOTES, VaultDestination.GENERATOR)).map {
        Slice(stringResource(it.fullLabel), it.icon, WheelAction.Navigate(it.destination), stringResource(it.shortLabel))
    }
    return listOf(
        Slice(stringResource(Res.string.global_fill_title), MonicaIcons.Action.login, WheelAction.Fill(), children = fill),
        Slice(stringResource(Res.string.providers_search_all), MonicaIcons.Action.search, WheelAction.Search, stringResource(Res.string.search)),
        pages[0], pages[1],
        Slice(stringResource(Res.string.plugin_toolbox), MonicaIcons.Settings.terminal, WheelAction.Tool(),
            stringResource(Res.string.extensions_title), shortcuts),
        pages[2], pages[3],
        Slice(stringResource(Res.string.global_fill_lock), MonicaIcons.Navigation.passwords, WheelAction.Lock),
    )
}

@Composable
internal fun PointerMenu(
    tools: List<LocalExtension>,
    onChoose: (WheelAction) -> Unit,
    onDismiss: () -> Unit,
    onFan: (WheelArc?) -> Unit = {},
) {
    val items = wheelItems(tools)
    var selection by remember { mutableStateOf<WheelSelection?>(null) }
    val parent = selection?.parent
    val selected = parent?.let(items::get)
    val children = selected?.children.orEmpty()
    val child = selection?.child?.let(children::get)
    val fan = childFan(parent, children.size)
    LaunchedEffect(fan) { onFan(fan) }
    val motion = desktopMotionEnabled()
    val weights = List(WHEEL_COUNT) { index ->
        animateFloatAsState(if (parent == index) 1f else 0f, if (motion) tween(155) else snap()).value
    }
    val arcs = wheelArcs(weights)
    val outerArcs = remember(fan, children.size) { childArcs(fan, children.size) }
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val title = child?.title ?: selected?.title ?: stringResource(Res.string.pointer_menu)
    val subtitle = when {
        child != null -> selected?.label
        children.isNotEmpty() -> children.joinToString(" · ") { it.label }
        else -> "Monica"
    }
    val choose by rememberUpdatedState(onChoose)
    val dismiss by rememberUpdatedState(onDismiss)
    val hit by rememberUpdatedState<(Offset) -> WheelSelection?> { wheelHit(it, arcs, parent, outerArcs) }
    val activate by rememberUpdatedState<(WheelSelection?) -> Unit> { target ->
        if (target == null) dismiss() else {
            val item = items[target.parent]
            choose((target.child?.let(item.children::get) ?: item).action)
        }
    }
    fun cycle(delta: Int) {
        val current = selection
        selection = when {
            current == null -> WheelSelection(if (delta > 0) 0 else items.lastIndex)
            current.child != null -> current.copy(child = (current.child + delta).mod(children.size))
            else -> WheelSelection((current.parent + delta).mod(items.size))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("pointer_menu").semantics {
        contentDescription = title
        customActions = items.flatMap { listOf(it) + it.children }.map { item ->
            CustomAccessibilityAction(item.title) { choose(item.action); true }
        }
    }.focusRequester(focus).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.Escape -> dismiss()
            Key.DirectionLeft -> cycle(-1)
            Key.DirectionRight -> cycle(1)
            Key.Tab -> cycle(if (event.isShiftPressed) -1 else 1)
            Key.DirectionUp -> if (parent != null && children.isNotEmpty()) selection = WheelSelection(parent, 0) else cycle(1)
            Key.DirectionDown -> if (parent != null && child != null) selection = WheelSelection(parent) else cycle(-1)
            Key.Enter, Key.NumPadEnter, Key.Spacebar -> selection?.let { activate(it) }
            else -> return@onPreviewKeyEvent false
        }
        true
    }.focusable().pointerInput(Unit) {
        awaitPointerEventScope {
            var pressed = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: continue
                val offset = (change.position - size.center.toOffset()) * (WHEEL_SIZE.toFloat() / size.width)
                val target = hit(offset)
                when (event.type) {
                    PointerEventType.Move, PointerEventType.Enter -> {
                        // Keep the fan open across the narrow gaps between levels.
                        if (target != null || offset.getDistance() < INNER || offset.getDistance() > CHILD_OUTER) selection = target
                        else selection = selection?.copy(child = null)
                    }
                    PointerEventType.Exit -> if (!pressed) selection = null
                    PointerEventType.Press -> {
                        pressed = event.buttons.isPrimaryPressed
                        if (!pressed) dismiss()
                    }
                    PointerEventType.Release -> if (pressed && !event.buttons.isPrimaryPressed) {
                        pressed = false
                        activate(target)
                    }
                }
            }
        }
    }, contentAlignment = Alignment.Center) {
        val unit = constraints.maxWidth.toFloat() / WHEEL_SIZE
        CompositionLocalProvider(LocalDensity provides Density(unit)) {
            Canvas(Modifier.fillMaxSize()) {
                translate(center.x, center.y) {
                    scale(unit, Offset.Zero) {
                        drawCircle(colors.surface, RIM, Offset.Zero)
                        if (fan != null) {
                            drawArc(colors.surface, fan.start, fan.sweep, true,
                                topLeft = Offset(-WHEEL_SIZE / 2f, -WHEEL_SIZE / 2f),
                                size = Size(WHEEL_SIZE.toFloat(), WHEEL_SIZE.toFloat()))
                        }
                        drawCircle(colors.surfaceContainerHigh, INNER - 6, Offset.Zero)
                        repeat(120) { tick ->
                            val angle = tick * 3f
                            val outer = if (fan?.contains(angle) == true) 215f else 159f
                            val major = tick % 5 == 0
                            drawLine(colors.onSurface.copy(alpha = if (major) 0.55f else 0.28f),
                                polar(outer, angle), polar(outer + if (major) 6 else 3, angle), 1f)
                        }
                        arcs.forEachIndexed { index, arc ->
                            val weight = weights[index]
                            drawPath(arc.path(INNER, OUTER + weight * (ACTIVE - OUTER)),
                                lerp(colors.surfaceContainerHighest, colors.onSurface, weight))
                            if (items[index].children.isNotEmpty() && parent != index) {
                                drawCircle(colors.primary, 2.5f, polar(OUTER - 9, arc.middle))
                            }
                        }
                        outerArcs.forEachIndexed { i, arc ->
                            val item = children[i]
                            val color = when (item.tone) {
                                "primary" -> colors.primaryContainer
                                "secondary" -> colors.secondaryContainer
                                "tertiary" -> colors.tertiaryContainer
                                else -> colors.surfaceContainerHighest
                            }
                            drawPath(arc.path(CHILD_INNER, CHILD_OUTER), if (item == child) colors.onSurface else color)
                        }
                    }
                }
            }
            Column(Modifier.width(134.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            items.forEachIndexed { i, item ->
                val active = weights[i] > 0.55f
                WheelLabel(item, arcs[i], 111f + weights[i] * 7f, active, false,
                    if (active) colors.surface else colors.onSurface)
            }
            children.forEachIndexed { i, item ->
                val ink = when {
                    item == child -> colors.surface
                    item.tone == "primary" -> colors.onPrimaryContainer
                    item.tone == "secondary" -> colors.onSecondaryContainer
                    item.tone == "tertiary" -> colors.onTertiaryContainer
                    else -> colors.onSurface
                }
                WheelLabel(item, outerArcs[i], 187f, true, true, ink)
            }
        }
    }
}

@Composable
private fun WheelLabel(item: Slice, arc: WheelArc, radius: Float, expanded: Boolean, outer: Boolean, ink: Color) {
    val offset = polar(radius, arc.middle)
    val angle = (arc.middle + 450f) % 360f
    val turn = if (angle in 90.01f..269.99f) angle - 180f else angle
    val width = (Math.toRadians(arc.sweep.toDouble()) * radius - 12).toFloat()
    Row(Modifier.graphicsLayer {
        translationX = offset.x * density
        translationY = offset.y * density
        rotationZ = if (expanded) turn else 0f
    }.widthIn(max = width.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!outer || item.tone != null) {
            Icon(item.icon, null, Modifier.size(if (outer) 16.dp else 24.dp), tint = ink)
        }
        if (expanded) Text(item.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = if (outer) TextAutoSize.StepBased(9.sp, 12.sp, 0.5.sp) else null,
            style = if (outer) MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp) else MaterialTheme.typography.labelLarge)
    }
}
