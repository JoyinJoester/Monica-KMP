package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.monicapass.kmp.domain.GeneratorStrength
import com.monicapass.kmp.domain.GeneratorStrengthLevel
import com.monicapass.kmp.domain.measureGeneratorStrength
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GeneratorMigratedResultCard(
    result: String,
    title: String? = null,
    showStrengthSection: Boolean = true,
    supportingInfo: String? = null,
    modifier: Modifier = Modifier,
    compactProgress: Float = 0f,
    wordList: Set<String> = emptySet(),
    reduceAnimations: Boolean = false,
    onCopy: (String) -> Unit,
    onCreateUsername: ((String) -> Unit)? = null,
    onCreatePassword: ((String) -> Unit)? = null
) {
    var showCopied by remember(result) { mutableStateOf(false) }
    var resultMenu by remember(result) { mutableStateOf(false) }
    val colorScheme = MaterialTheme.colorScheme
    val progress = compactProgress.coerceIn(0f, 1f)
    // Keep discrete text/layout changes until the continuous size transition is
    // effectively complete, preventing a visible jump at the end of the drag.
    val compactMode = progress >= 0.999f
    val strengthResult by produceState<GeneratorStrength?>(null, result, wordList) { value = measureGeneratorStrength(result, wordList) }
    val strengthColor = when (strengthResult?.level) {
        GeneratorStrengthLevel.VERY_WEAK -> colorScheme.error
        GeneratorStrengthLevel.WEAK -> colorScheme.tertiary
        GeneratorStrengthLevel.FAIR -> colorScheme.secondary
        GeneratorStrengthLevel.STRONG -> colorScheme.primary
        GeneratorStrengthLevel.VERY_STRONG -> colorScheme.primary
        null -> colorScheme.onSurfaceVariant
    }

    LaunchedEffect(showCopied) {
        if (showCopied) {
            kotlinx.coroutines.delay(1500)
            showCopied = false
        }
    }

    val buttonColor by animateColorAsState(
        targetValue = if (showCopied)
            colorScheme.tertiaryContainer
        else
            if (isDesktopUi) colorScheme.primary else colorScheme.secondaryContainer,
        animationSpec = if (reduceAnimations) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "button_color"
    )
    val buttonContentColor by animateColorAsState(
        targetValue = if (showCopied) {
            colorScheme.onTertiaryContainer
        } else {
            if (isDesktopUi) colorScheme.onPrimary else colorScheme.onSecondaryContainer
        },
        animationSpec = if (reduceAnimations) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "button_content_color"
    )
    val cardPadding = 20.dp - 10.dp * progress
    val headerIconSize = 24.dp - 6.dp * progress
    val headerSpacing = 16.dp - 8.dp * progress
    val resultMaxHeight = (120.dp - 92.dp * progress) *
        if (isDesktopUi) LocalDensity.current.fontScale.coerceAtLeast(1f) else 1f
    val infoSpacing = 12.dp - 6.dp * progress
    val infoText = supportingInfo ?: stringResource(Res.string.length_chars, result.length)
    val infoIconSize = 16.dp - 2.dp * progress
    val cardElevation = if (isDesktopUi) 0.dp else 4.dp * (1f - progress)
    val cardContainerColor = if (isDesktopUi) {
        androidx.compose.ui.graphics.lerp(
            colorScheme.surfaceContainer,
            colorScheme.surfaceContainerHigh,
            progress
        )
    } else {
        androidx.compose.ui.graphics.lerp(
            colorScheme.primaryContainer,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            progress
        )
    }
    val resultTextStyle = when {
        compactMode && result.length > 72 -> MaterialTheme.typography.bodySmall.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp
        )
        compactMode -> MaterialTheme.typography.titleMedium.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            letterSpacing = 0.sp
        )
        result.length >= 96 -> MaterialTheme.typography.bodyMedium.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.sp
        )
        result.length >= 64 -> MaterialTheme.typography.bodyMedium.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp
        )
        result.length >= 40 -> MaterialTheme.typography.titleMedium.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp
        )
        result.length >= 24 -> MaterialTheme.typography.titleLarge.copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp
        )
        else -> (if (isDesktopUi) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall).copy(
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            lineHeight = (if (isDesktopUi) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall).lineHeight * 1.2f,
            letterSpacing = 0.sp
        )
    }
    val resultTextScrollState = rememberScrollState()
    LaunchedEffect(result) { resultTextScrollState.scrollTo(0) }

    Box {
    Card(
        onClick = { resultMenu = true },
        modifier = modifier.testTag("generator_result")
            .fillMaxWidth(),
        elevation = CardDefaults.cardElevation(
            defaultElevation = cardElevation
        ),
        shape = if (isDesktopUi && !compactMode) DesktopExpressive.identity else MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = cardContainerColor
        )
    ) {
        val isCompact = compactMode
        val cardHeadlineColor = if (isCompact) colorScheme.onSurfaceVariant else if (isDesktopUi) colorScheme.onSurface else colorScheme.onPrimaryContainer
        val cardMetaColor = if (isCompact || isDesktopUi) colorScheme.onSurfaceVariant else colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(cardPadding)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        if (isDesktopUi && !isCompact) {
                            Surface(
                                modifier = Modifier.size(36.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Key,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(headerIconSize)
                            )
                        }
                        Text(
                            text = title ?: stringResource(Res.string.generated_password),
                            style = if (isCompact) MaterialTheme.typography.labelLarge else if (isDesktopUi) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cardHeadlineColor,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    FilledTonalButton(
                        modifier = Modifier.heightIn(min = if (isDesktopUi && !isCompact) 44.dp else 40.dp).testTag("generator_copy_result"),
                        shapes = ButtonDefaults.shapes(),
                        onClick = {
                            onCopy(result)
                            showCopied = true
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = buttonColor,
                            contentColor = buttonContentColor
                        ),
                        contentPadding = if (isCompact) {
                            PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        } else {
                            PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        }
                    ) {
                        AnimatedContent(
                            targetState = showCopied,
                            transitionSpec = {
                                if (reduceAnimations) EnterTransition.None togetherWith ExitTransition.None else fadeIn(animationSpec = tween(200)) togetherWith
                                    fadeOut(animationSpec = tween(200))
                            },
                            label = "icon_animation"
                        ) { copied ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (copied) Icons.Default.Done else Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(if (isCompact) 16.dp else 18.dp)
                                )
                                if (!isCompact) {
                                    Text(
                                        text = if (copied) stringResource(Res.string.generator_copied) else stringResource(Res.string.copy),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(headerSpacing))

                if (result.isNotEmpty()) {
                    val valueWrapper = if (isDesktopUi && !isCompact) {
                        Modifier
                            .fillMaxWidth()
                            .background(colorScheme.surfaceContainerLowest, RoundedCornerShape(18.dp))
                            .padding(horizontal = 20.dp, vertical = 18.dp)
                    } else Modifier.fillMaxWidth()
                    Box(
                        modifier = valueWrapper
                            .testTag("generator-result-viewport")
                            .heightIn(max = resultMaxHeight)
                            .then(
                                if (isCompact) {
                                    Modifier
                                } else {
                                    Modifier.verticalScroll(resultTextScrollState)
                                }
                            )
                    ) {
                        androidx.compose.runtime.key(result) {
                            Text(
                                text = colorizeGeneratorValue(result),
                                modifier = Modifier.testTag("generator-result-value"),
                                style = resultTextStyle,
                                fontWeight = FontWeight.Medium,
                                maxLines = if (isCompact) 1 else Int.MAX_VALUE,
                                overflow = if (isCompact) TextOverflow.Ellipsis else TextOverflow.Clip
                            )
                        }
                    }
                }

                if (showStrengthSection || infoText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(infoSpacing))
                }

                if (showStrengthSection) {
                    val activeSegments = when (strengthResult?.level) {
                        GeneratorStrengthLevel.VERY_WEAK -> 1
                        GeneratorStrengthLevel.WEAK -> 2
                        GeneratorStrengthLevel.FAIR -> 3
                        GeneratorStrengthLevel.STRONG -> 4
                        GeneratorStrengthLevel.VERY_STRONG -> 5
                        null -> 0
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isDesktopUi && !isCompact && infoText.isNotBlank()) infoText else stringResource(Res.string.legacy_ui_security_level),
                                modifier = Modifier.weight(1f),
                                style = if (isCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                                color = cardMetaColor
                            )
                            Surface(
                                shape = CircleShape,
                                color = strengthColor.copy(alpha = 0.14f),
                                contentColor = strengthColor
                            ) {
                                Text(
                                    text = generatorStrengthLabel(strengthResult?.level),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = if (isCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (isDesktopUi && !isCompact) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (segment in 1..5) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(6.dp)
                                            .background(
                                                color = if (segment <= activeSegments) strengthColor else colorScheme.surfaceContainerHighest,
                                                shape = CircleShape,
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                if (result.isNotEmpty() && infoText.isNotBlank() && !(showStrengthSection && isDesktopUi && !isCompact)) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = cardMetaColor,
                            modifier = Modifier.size(infoIconSize)
                        )
                        Text(
                            text = infoText,
                            style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                            color = cardMetaColor
                        )
                    }
                }
                if (isDesktopUi && !isCompact && (onCreatePassword != null || onCreateUsername != null)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        onCreatePassword?.let { create ->
                            FilledTonalButton(
                                onClick = { create(result) },
                                modifier = Modifier.testTag("generator-create-password"),
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.generator_create_password))
                            }
                        }
                        onCreateUsername?.let { create ->
                            TextButton(
                                onClick = { create(result) },
                                modifier = Modifier.testTag("generator-create-username"),
                            ) {
                                Icon(Icons.Default.Person, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.generator_create_username))
                            }
                        }
                    }
                }
        }
    }
    MonicaDropdownMenu(expanded = resultMenu, onDismissRequest = { resultMenu = false },
        modifier = Modifier.widthIn(max = 360.dp)) {
        MonicaDropdownMenuItem(text = { Column {
            Text(stringResource(Res.string.copy))
            Text(result, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
        } }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
            onClick = { resultMenu = false; onCopy(result); showCopied = true })
        if (onCreateUsername != null || onCreatePassword != null) HorizontalDivider()
        onCreateUsername?.let { create -> MonicaDropdownMenuItem(
            text = { Text(stringResource(Res.string.generator_create_username)) },
            leadingIcon = { Icon(Icons.Default.Add, null) },
            onClick = { resultMenu = false; create(result) }) }
        onCreatePassword?.let { create -> MonicaDropdownMenuItem(
            text = { Text(stringResource(Res.string.generator_create_password)) },
            leadingIcon = { Icon(Icons.Default.Add, null) },
            onClick = { resultMenu = false; create(result) }) }
    }
    }

}

@Composable
private fun generatorStrengthLabel(level: GeneratorStrengthLevel?): String = when(level) {
    GeneratorStrengthLevel.VERY_WEAK -> stringResource(Res.string.strength_very_weak)
    GeneratorStrengthLevel.WEAK -> stringResource(Res.string.strength_weak)
    GeneratorStrengthLevel.FAIR -> stringResource(Res.string.strength_fair)
    GeneratorStrengthLevel.STRONG -> stringResource(Res.string.strength_strong)
    GeneratorStrengthLevel.VERY_STRONG -> stringResource(Res.string.strength_very_strong)
    null -> "…"
}

@Composable
private fun colorizeGeneratorValue(value: String): AnnotatedString = buildAnnotatedString {
    val colors = MaterialTheme.colorScheme
    value.forEach { char ->
        val color = when {
            char.isDigit() -> colors.primary
            !char.isLetter() -> colors.tertiary
            else -> colors.onSurface
        }
        withStyle(SpanStyle(color = color)) { append(char) }
    }
}
