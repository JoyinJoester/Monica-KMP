package com.monicapass.kmp.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.graphics.shapes.*
import com.monicapass.kmp.ui.LocalReduceAnimations
import com.monicapass.kmp.ui.monicaFastSpatialSpec
import kotlinx.coroutines.delay

/** Material 3 Expressive organic polygons powered by official androidx.graphics.shapes. */
object ExpressiveShapeTokens {
    val Squircle: RoundedPolygon by lazy {
        RoundedPolygon.rectangle(width = 2f, height = 2f, rounding = CornerRounding(0.62f, 0.72f)).normalized()
    }
    val SoftSquare: RoundedPolygon by lazy {
        RoundedPolygon.rectangle(width = 2f, height = 2f, rounding = CornerRounding(0.45f, 0.55f)).normalized()
    }
    val Circle: RoundedPolygon by lazy { RoundedPolygon.circle(numVertices = 10).normalized() }
    val Cookie6: RoundedPolygon by lazy {
        RoundedPolygon.star(6, radius = 1f, innerRadius = 0.80f, rounding = CornerRounding(0.32f, 0.25f), innerRounding = CornerRounding(0.32f, 0.25f)).normalized()
    }
    val Cookie9: RoundedPolygon by lazy {
        RoundedPolygon.star(9, radius = 1f, innerRadius = 0.84f, rounding = CornerRounding(0.30f, 0.20f), innerRounding = CornerRounding(0.30f, 0.20f)).normalized()
    }
    val Cookie12: RoundedPolygon by lazy {
        RoundedPolygon.star(12, radius = 1f, innerRadius = 0.86f, rounding = CornerRounding(0.28f, 0.20f), innerRounding = CornerRounding(0.28f, 0.20f)).normalized()
    }
    val SoftBurst: RoundedPolygon by lazy {
        RoundedPolygon.star(10, radius = 1f, innerRadius = 0.76f, rounding = CornerRounding(0.24f, 0.25f), innerRounding = CornerRounding(0.24f, 0.25f)).normalized()
    }
    val Clover4: RoundedPolygon by lazy {
        RoundedPolygon.star(4, radius = 1f, innerRadius = 0.64f, rounding = CornerRounding(0.36f, 0.35f), innerRounding = CornerRounding(0.24f, 0.25f)).normalized()
    }
    val Sunny: RoundedPolygon by lazy {
        RoundedPolygon.star(8, radius = 1f, innerRadius = 0.78f, rounding = CornerRounding(0.22f, 0.20f), innerRounding = CornerRounding(0.22f, 0.20f)).normalized()
    }
    val Pill: RoundedPolygon by lazy { RoundedPolygon.pill(width = 1.15f, height = 0.88f, smoothing = 0.4f).normalized() }
    val LoaderSequence: List<RoundedPolygon> by lazy { listOf(SoftBurst, Cookie9, Clover4, Sunny, Cookie6) }
}

private fun List<Cubic>.toComposePath(size: Size, rotationDegrees: Float = 0f): Path {
    val path = Path()
    if (isEmpty()) return path
    val first = first()
    path.moveTo(first.anchor0X, first.anchor0Y)
    for (c in this) path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    path.close()
    val scale = minOf(size.width, size.height)
    val transform = Matrix().apply {
        translate((size.width - scale) / 2f, (size.height - scale) / 2f)
        scale(scale, scale)
        if (rotationDegrees != 0f) {
            translate(0.5f, 0.5f); rotateZ(rotationDegrees); translate(-0.5f, -0.5f)
        }
    }
    path.transform(transform)
    return path
}

class RoundedPolygonShape(private val polygon: RoundedPolygon, private val rotationDegrees: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(polygon.cubics.toComposePath(size, rotationDegrees))
}

class MorphShape(private val morph: Morph, private val progress: Float, private val rotationDegrees: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(morph.asCubics(progress.coerceIn(0f, 1f)).toComposePath(size, rotationDegrees))
}

/** Material 3 Expressive morphing polygon loading indicator backed by androidx.graphics.shapes.Morph. */
@Composable
fun MonicaExpressiveLoader(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    contained: Boolean = false,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    reduceAnimations: Boolean = LocalReduceAnimations.current,
) {
    val shapes = ExpressiveShapeTokens.LoaderSequence
    val morphs = remember { shapes.indices.map { i -> Morph(shapes[i], shapes[(i + 1) % shapes.size]) } }
    var step by remember { mutableIntStateOf(0) }
    val morphProgress = remember { Animatable(0f) }

    LaunchedEffect(reduceAnimations) {
        if (reduceAnimations) { morphProgress.snapTo(0f); return@LaunchedEffect }
        while (true) {
            morphProgress.snapTo(0f)
            morphProgress.animateTo(1f, animationSpec = spring(dampingRatio = 0.65f, stiffness = 220f))
            step = (step + 1) % morphs.size
            delay(140)
        }
    }

    val rotation = if (reduceAnimations) 0f else {
        val infinite = rememberInfiniteTransition(label = "expressive_loader_rotation")
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(5600, easing = LinearEasing), RepeatMode.Restart),
            label = "expressive_loader_angle",
        )
        angle
    }

    val canvas: @Composable () -> Unit = {
        val activeMorph = morphs[step]
        val progress = morphProgress.value
        Canvas(Modifier.size(if (contained) size * 0.72f else size)) {
            val path = activeMorph.asCubics(progress.coerceIn(0f, 1f)).toComposePath(this.size)
            rotate(rotation) { drawPath(path = path, color = color) }
        }
    }

    if (contained) {
        Surface(modifier = modifier.progressSemantics().size(size), shape = CircleShape, color = containerColor) {
            Box(contentAlignment = Alignment.Center) { canvas() }
        }
    } else {
        Box(modifier = modifier.progressSemantics().size(size), contentAlignment = Alignment.Center) { canvas() }
    }
}

/** Playful organic M3E emblem that morphs smoothly between polygons on hover or selection. */
@Composable
fun ExpressiveEmblem(
    polygon: RoundedPolygon = ExpressiveShapeTokens.Cookie9,
    activePolygon: RoundedPolygon = ExpressiveShapeTokens.SoftBurst,
    active: Boolean = false,
    size: Dp = 44.dp,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val morph = remember(polygon, activePolygon) { Morph(polygon, activePolygon) }
    val progress by animateFloatAsState(if (active) 1f else 0f, monicaFastSpatialSpec(), label = "emblem_morph")
    val rotation by animateFloatAsState(if (active) 12f else 0f, monicaFastSpatialSpec(), label = "emblem_rotate")
    val shape = remember(morph, progress, rotation) {
        when {
            progress <= 0.001f -> RoundedPolygonShape(polygon, rotation)
            progress >= 0.999f -> RoundedPolygonShape(activePolygon, rotation)
            else -> MorphShape(morph, progress, rotation)
        }
    }
    Surface(modifier = modifier.size(size).clip(shape), shape = shape, color = containerColor, contentColor = contentColor) {
        Box(contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

/** Expressive M3E empty state featuring an organic polygon emblem and clear hierarchy. */
@Composable
fun ExpressiveEmptyState(
    icon: ImageVector,
    title: String,
    description: String? = null,
    polygon: RoundedPolygon = ExpressiveShapeTokens.Cookie9,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ExpressiveEmblem(
                polygon = polygon,
                activePolygon = ExpressiveShapeTokens.SoftBurst,
                active = false,
                size = 76.dp,
                containerColor = containerColor,
                contentColor = contentColor,
            ) { Icon(icon, contentDescription = null, modifier = Modifier.size(34.dp)) }
            Spacer(Modifier.height(18.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (action != null) { Spacer(Modifier.height(18.dp)); action() }
        }
    }
}
