package com.monicapass.kmp.platform

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
import androidx.graphics.shapes.Morph
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.extensions.LocalExtension
import com.monicapass.kmp.extensions.WheelTheme
import com.monicapass.kmp.ui.components.MorphPolygonShape
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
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
        Slice(stringResource(Res.string.global_fill_title), MonicaIcons.Action.login, WheelAction.Fill(), children = fill, tone = "primary"),
        Slice(stringResource(Res.string.providers_search_all), MonicaIcons.Action.search, WheelAction.Search, stringResource(Res.string.search)),
        pages[0], pages[1],
        Slice(stringResource(Res.string.plugin_toolbox), MonicaIcons.Settings.terminal, WheelAction.Tool(),
            stringResource(Res.string.extensions_title), shortcuts, tone = "tertiary"),
        pages[2], pages[3],
        Slice(stringResource(Res.string.global_fill_lock), MonicaIcons.Navigation.passwords, WheelAction.Lock),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PointerMenu(
    tools: List<LocalExtension>,
    onChoose: (WheelAction) -> Unit,
    onDismiss: () -> Unit,
    theme: WheelTheme = WheelTheme(),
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
        animateFloatAsState(if (parent == index) 1f else 0f, if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap()).value.coerceIn(0f, 1f)
    }
    val arcs = wheelArcs(weights)
    val outerArcs = remember(fan, children.size) { childArcs(fan, children.size) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val title = child?.title ?: selected?.title ?: stringResource(Res.string.pointer_menu)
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
                    PointerEventType.Exit -> if (!pressed) {
                        // Windows can report an exit in the transparent gap on the way to a child.
                        val active = selection?.parent
                        selection = if (active != null && items[active].children.isNotEmpty() &&
                            offset.getDistance() in INNER..CHILD_OUTER) WheelSelection(active) else null
                    }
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
        WheelFace(items, selection, weights, arcs, outerArcs, theme)
    }
}

@Composable
internal fun PointerMenuPreview(theme: WheelTheme) {
    val weights = remember { List(WHEEL_COUNT) { 0f } }
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).testTag("wheel_theme_sample"),
        contentAlignment = Alignment.Center) {
        WheelFace(wheelItems(emptyList()), null, weights, wheelArcs(weights), emptyList(), theme,
            diameter = RIM * 2)
    }
}

@Composable
private fun wheelColors(theme: WheelTheme): ColorScheme {
    val base = MaterialTheme.colorScheme
    return remember(base, theme) {
        if (theme.primary == null && theme.secondary == null && theme.tertiary == null) return@remember base
        fun seed(rgb: String?, fallback: Color): Long = rgb?.let { 0xFF000000L or it.drop(1).toLong(16) }
            ?: fallback.toArgb().toLong()
        generateCustomMaterialColorScheme(base.surface.luminance() < 0.5f, CustomColorSeeds(
            primary = seed(theme.primary, base.primary), secondary = seed(theme.secondary, base.secondary),
            tertiary = seed(theme.tertiary, base.tertiary), neutral = base.surface.toArgb().toLong(),
            neutralVariant = base.surfaceVariant.toArgb().toLong(),
        ))
    }
}

private data class WheelTone(val fill: Color, val ink: Color, val active: Color, val activeInk: Color)

private fun ColorScheme.tone(name: String?) = when (name) {
    "tertiary" -> WheelTone(tertiaryContainer, onTertiaryContainer, tertiary, onTertiary)
    "secondary" -> WheelTone(secondaryContainer, onSecondaryContainer, secondary, onSecondary)
    "primary" -> WheelTone(primaryContainer, onPrimaryContainer, primary, onPrimary)
    else -> WheelTone(lerp(surface, secondaryContainer, 0.6f), onSecondaryContainer, primary, onPrimary)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BoxWithConstraintsScope.WheelFace(
    items: List<Slice>, selection: WheelSelection?, weights: List<Float>, arcs: List<WheelArc>,
    outerArcs: List<WheelArc>, theme: WheelTheme,
    diameter: Float = WHEEL_SIZE.toFloat(),
) {
    val unit = constraints.maxWidth.toFloat() / diameter
    val selected = selection?.let { items[it.parent] }
    val children = selected?.children.orEmpty()
    val child = selection?.child?.let(children::get)
    val colors = wheelColors(theme)
    val tones = remember(colors, items) { items.map { colors.tone(it.tone) } }
    val outerTones = remember(colors, selected) { children.map { colors.tone(it.tone ?: selected?.tone) } }
    val rounding = theme.cornerRadius.toFloat()
    val centerTone = colors.tone(child?.tone ?: selected?.tone ?: "primary")
    val motion = desktopMotionEnabled()
    val progress = weights.max()
    val childWeights = children.mapIndexed { index, _ ->
        animateFloatAsState(
            if (selection?.child == index) 1f else 0f,
            if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
            label = "wheelChildSelection",
        ).value.coerceIn(0f, 1f)
    }
    val morph = remember(theme.center) {
        val shape = when (theme.center) {
            "burst" -> MaterialShapes.SoftBurst
            "circle" -> MaterialShapes.Circle
            "clover" -> MaterialShapes.Clover4Leaf
            else -> MaterialShapes.Cookie9Sided
        }
        Morph(shape, MaterialShapes.Circle)
    }
    CompositionLocalProvider(LocalDensity provides Density(unit)) {
        Canvas(Modifier.fillMaxSize()) {
            translate(center.x, center.y) {
                scale(unit, Offset.Zero) {
                    arcs.forEachIndexed { index, arc ->
                        val weight = weights[index]
                        val tone = tones[index]
                        drawPath(arc.path(INNER, OUTER + weight * (ACTIVE - OUTER), rounding, weight),
                            lerp(tone.fill, tone.active, weight))
                    }
                    outerArcs.forEachIndexed { index, arc ->
                        val tone = outerTones[index]
                        drawPath(arc.path(CHILD_INNER, CHILD_OUTER, rounding),
                            lerp(tone.fill, tone.active, childWeights[index]))
                    }
                }
            }
        }
        Box(Modifier.size(150.dp).graphicsLayer { rotationZ = progress * 16f }
            .background(lerp(centerTone.active, centerTone.fill, progress), MorphPolygonShape(morph, progress)))
        val ink = if (progress < 0.5f) centerTone.activeInk else centerTone.ink
        Column(Modifier.width(126.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(child?.icon ?: selected?.icon ?: MonicaIcons.Field.security, null, Modifier.size(32.dp), tint = ink)
            Text(child?.title ?: selected?.title ?: stringResource(Res.string.pointer_menu),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(14.sp, 22.sp, 1.sp))
            if (child != null || selected == null) {
                Text(selected?.label ?: "Monica", style = MaterialTheme.typography.labelMedium,
                    color = ink, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items.forEachIndexed { i, item ->
            val active = weights[i] >= 0.5f
            val tone = tones[i]
            val tint = if (active) tone.activeInk else tone.ink
            val arc = arcs[i]
            val offset = polar(if (item.children.isEmpty()) 118f else 114f, arc.middle)
            Icon(item.icon, null, Modifier.graphicsLayer {
                translationX = offset.x * density
                translationY = offset.y * density
                scaleX = 1f + 0.18f * weights[i]
                scaleY = scaleX
            }.size(theme.iconSize.dp), tint = tint)
            if (item.children.isNotEmpty()) {
                val arrow = polar(143f, arc.middle)
                Icon(MonicaIcons.Action.expandLess, null, Modifier.graphicsLayer {
                    translationX = arrow.x * density
                    translationY = arrow.y * density
                    rotationZ = arc.middle + 90f
                }.size(16.dp), tint = tint)
            }
        }
        children.forEachIndexed { i, item ->
            val tone = outerTones[i]
            WheelLabel(item, outerArcs[i], if (childWeights[i] >= .5f) tone.activeInk else tone.ink, childWeights[i])
        }
    }
}

@Composable
private fun WheelLabel(item: Slice, arc: WheelArc, ink: Color, emphasis: Float) {
    val radius = (CHILD_INNER + CHILD_OUTER) / 2f
    val offset = polar(radius, arc.middle)
    val angle = (arc.middle + 450f) % 360f
    val turn = if (angle in 90.01f..269.99f) angle - 180f else angle
    val width = (Math.toRadians(arc.sweep.toDouble()) * radius - 12).toFloat()
    Column(Modifier.graphicsLayer {
        translationX = offset.x * density
        translationY = offset.y * density
        rotationZ = turn
    }.widthIn(max = width.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(item.icon, null, Modifier.size(17.dp).graphicsLayer {
            scaleX = 1f + .15f * emphasis
            scaleY = scaleX
        }, tint = ink)
        Text(item.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(9.sp, 12.sp, 0.5.sp),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp))
    }
}
