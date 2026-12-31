@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.monicapass.kmp.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.graphics.shapes.Morph
import com.monicapass.kmp.ui.LocalMaterialMotionEnabled
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.hide_password
import monica_kmp.composeapp.generated.resources.show_password
import org.jetbrains.compose.resources.stringResource

/**
 * Material 3 Expressive password / identity verification dialog.
 *
 * Features a morphing geometric security emblem, optional context target card, sculpted connected
 * password + biometric group, damped horizontal error shake, single-driver inline error reveal,
 * desktop modal backdrop blur tracking, and adaptive narrow/large-font layouts.
 */
@Composable
internal fun MonicaPasswordVerificationDialog(
    title: String,
    password: String,
    onPasswordChange: (String) -> Unit,
    passwordLabel: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    targetTitle: String? = null,
    targetMeta: String? = null,
    icon: ImageVector = MonicaIcons.Field.security,
    confirmIcon: ImageVector? = null,
    destructive: Boolean = false,
    busy: Boolean = false,
    errorMessage: String? = null,
    errorTrigger: Int = 0,
    allowBlankPassword: Boolean = false,
    biometricLabel: String? = null,
    onBiometricClick: (() -> Unit)? = null,
    showPasswordContentDescription: String? = null,
    hidePasswordContentDescription: String? = null,
    reduceAnimations: Boolean = false,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val hasError = !errorMessage.isNullOrBlank()
    val showBiometric = !biometricLabel.isNullOrBlank() && onBiometricClick != null
    val canConfirm = !busy && (allowBlankPassword || password.isNotBlank())
    val resolvedShowDesc = showPasswordContentDescription ?: stringResource(Res.string.show_password)
    val resolvedHideDesc = hidePasswordContentDescription ?: stringResource(Res.string.hide_password)

    LaunchedEffect(busy) {
        if (busy) keyboardController?.hide()
    }

    val submit: () -> Unit = {
        if (canConfirm) {
            keyboardController?.hide()
            onConfirm()
        }
    }

    MonicaVerificationDialogShell(
        title = title,
        icon = icon,
        confirmLabel = confirmLabel,
        cancelLabel = cancelLabel,
        confirmIcon = confirmIcon,
        destructive = destructive,
        hasError = hasError,
        busy = busy,
        canConfirm = canConfirm,
        dialogTestTag = "monica_verification_dialog",
        onConfirm = submit,
        onDismiss = onDismiss,
        reduceAnimations = reduceAnimations,
        modifier = modifier,
    ) { palette, compactLayout, motionEnabled ->
        val trimmedSubtitle = subtitle?.trim().orEmpty()
        if (trimmedSubtitle.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = trimmedSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                overflow = TextOverflow.Clip,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (!targetTitle.isNullOrBlank() || !targetMeta.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            VerificationTargetCard(
                targetTitle = targetTitle,
                targetMeta = targetMeta,
                palette = palette,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        PasswordVerificationSection(
            password = password,
            onPasswordChange = onPasswordChange,
            passwordLabel = passwordLabel,
            errorMessage = errorMessage,
            errorTrigger = errorTrigger,
            hasError = hasError,
            busy = busy,
            canConfirm = canConfirm,
            showBiometric = showBiometric,
            biometricLabel = biometricLabel.orEmpty(),
            onBiometricClick = { if (!busy) onBiometricClick?.invoke() },
            showPasswordDescription = resolvedShowDesc,
            hidePasswordDescription = resolvedHideDesc,
            palette = palette,
            compactField = compactLayout,
            motionEnabled = motionEnabled,
            reduceAnimations = reduceAnimations,
            onSubmit = submit,
        )
    }
}

/**
 * Material 3 Expressive action / destructive confirmation dialog (e.g., move-to-trash, archive,
 * irreversible clear actions).
 */
@Composable
internal fun MonicaActionConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    targetTitle: String? = null,
    targetMeta: String? = null,
    icon: ImageVector = MonicaIcons.Action.delete,
    confirmIcon: ImageVector? = null,
    destructive: Boolean = true,
    busy: Boolean = false,
    reduceAnimations: Boolean = false,
) {
    MonicaVerificationDialogShell(
        title = title,
        icon = icon,
        confirmLabel = confirmLabel,
        cancelLabel = cancelLabel,
        confirmIcon = confirmIcon,
        destructive = destructive,
        hasError = false,
        busy = busy,
        canConfirm = !busy,
        dialogTestTag = "monica_confirmation_dialog",
        onConfirm = { if (!busy) onConfirm() },
        onDismiss = onDismiss,
        reduceAnimations = reduceAnimations,
        modifier = modifier,
    ) { palette, _, _ ->
        val hasTarget = !targetTitle.isNullOrBlank() || !targetMeta.isNullOrBlank()
        val trimmedMessage = message.trim()

        if (hasTarget) {
            Spacer(modifier = Modifier.height(16.dp))
            VerificationTargetCard(
                targetTitle = targetTitle,
                targetMeta = targetMeta,
                palette = palette,
            )
            if (trimmedMessage.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = trimmedMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else if (trimmedMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = palette.panelContainer,
            ) {
                Text(
                    text = trimmedMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}

@Immutable
internal data class VerificationDialogPalette(
    val isLight: Boolean,
    val isOled: Boolean,
    val dialogContainer: Color,
    val dialogBorder: Color,
    val panelContainer: Color,
    val subtleBorder: Color,
    val fieldFocusedContainer: Color,
    val fieldIdleBorder: Color,
    val cancelContainer: Color,
)

@Composable
private fun rememberVerificationDialogPalette(): VerificationDialogPalette {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val isOled = !isLight && colors.background.luminance() < 0.01f
    return VerificationDialogPalette(
        isLight = isLight,
        isOled = isOled,
        dialogContainer = when {
            isLight -> colors.surfaceContainerLowest
            isOled -> colors.surfaceContainerLow
            else -> colors.surfaceContainerHigh
        },
        dialogBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.38f
                isLight -> 0.24f
                else -> 0.28f
            },
        ),
        panelContainer = when {
            isLight -> colors.surfaceContainer
            isOled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        },
        subtleBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.28f
                isLight -> 0.20f
                else -> 0.22f
            },
        ),
        fieldFocusedContainer = when {
            isLight -> colors.surfaceContainerHigh
            isOled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerHighest
        },
        fieldIdleBorder = colors.outlineVariant.copy(
            alpha = when {
                isOled -> 0.42f
                isLight -> 0.34f
                else -> 0.36f
            },
        ),
        cancelContainer = when {
            isLight -> colors.surfaceContainerHigh
            isOled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerHighest
        },
    )
}

@Composable
internal fun MonicaVerificationDialogShell(
    title: String,
    icon: ImageVector,
    confirmLabel: String,
    cancelLabel: String,
    confirmIcon: ImageVector?,
    destructive: Boolean,
    hasError: Boolean,
    busy: Boolean,
    canConfirm: Boolean,
    dialogTestTag: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    reduceAnimations: Boolean,
    modifier: Modifier = Modifier,
    actionTagPrefix: String = "monica_verification",
    maxDialogWidth: Dp = 436.dp,
    body: @Composable ColumnScope.(
        palette: VerificationDialogPalette,
        compactLayout: Boolean,
        motionEnabled: Boolean,
    ) -> Unit,
) {
    if (isDesktopUi) TrackDesktopModal()

    val motionEnabled = materialMotionEnabled() && !reduceAnimations
    val motion = MaterialTheme.motionScheme
    val entrance = remember(motionEnabled) { Animatable(if (motionEnabled) 0f else 1f) }
    LaunchedEffect(motionEnabled) {
        if (motionEnabled) {
            entrance.animateTo(1f, motion.fastSpatialSpec())
        } else {
            entrance.snapTo(1f)
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !busy,
            dismissOnClickOutside = !busy,
        ),
    ) {
        CompositionLocalProvider(LocalMaterialMotionEnabled provides motionEnabled) {
            val palette = rememberVerificationDialogPalette()
            val density = LocalDensity.current
            val fontScale = density.fontScale

            BoxWithConstraints(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .widthIn(max = maxDialogWidth),
                contentAlignment = Alignment.Center,
            ) {
                val dialogWidth = maxWidth
                val dialogMaxHeight = maxHeight.coerceAtLeast(200.dp)

                val compactLayout = dialogWidth < 330.dp || fontScale >= 1.45f
                val stackActions = dialogWidth < 320.dp || fontScale >= 1.45f
                val stackHeader = dialogWidth < 320.dp && fontScale >= 1.6f
                val scrollFooterWithBody = dialogMaxHeight < 360.dp ||
                    (dialogMaxHeight < 440.dp && fontScale >= 1.55f)
                val innerHorizontalPadding = if (compactLayout) 18.dp else 24.dp
                val innerTopPadding = if (compactLayout) 20.dp else 24.dp
                val innerBottomPadding = if (compactLayout) 18.dp else 22.dp
                val scrollState = rememberScrollState()

                Surface(
                    modifier = modifier
                        .testTag(dialogTestTag)
                        .width(dialogWidth)
                        .heightIn(max = dialogMaxHeight)
                        .graphicsLayer {
                            val p = if (motionEnabled) entrance.value else 1f
                            alpha = (p * 1.5f).coerceIn(0f, 1f)
                            val s = 0.94f + 0.06f * p
                            scaleX = s
                            scaleY = s
                            translationY = 12.dp.toPx() * (1f - p)
                        },
                    shape = RoundedCornerShape(30.dp),
                    color = palette.dialogContainer,
                    border = BorderStroke(1.dp, palette.dialogBorder),
                    tonalElevation = 0.dp,
                    shadowElevation = if (palette.isLight) 10.dp else 16.dp,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(scrollState)
                                .padding(
                                    start = innerHorizontalPadding,
                                    end = innerHorizontalPadding,
                                    top = innerTopPadding,
                                    bottom = if (scrollFooterWithBody) innerBottomPadding else 14.dp,
                                ),
                        ) {
                            VerificationDialogHeader(
                                title = title,
                                icon = icon,
                                destructive = destructive,
                                hasError = hasError,
                                busy = busy,
                                stacked = stackHeader,
                                motionEnabled = motionEnabled,
                            )

                            body(palette, compactLayout, motionEnabled)

                            if (scrollFooterWithBody) {
                                Spacer(modifier = Modifier.height(18.dp))
                                VerificationActionFooter(
                                    actionTagPrefix = actionTagPrefix,
                                    confirmLabel = confirmLabel,
                                    cancelLabel = cancelLabel,
                                    confirmIcon = confirmIcon,
                                    destructive = destructive,
                                    canConfirm = canConfirm,
                                    busy = busy,
                                    stacked = stackActions,
                                    palette = palette,
                                    motionEnabled = motionEnabled,
                                    onConfirm = onConfirm,
                                    onDismiss = onDismiss,
                                )
                            }
                        }

                        if (!scrollFooterWithBody) {
                            val dividerAlpha by animateFloatAsState(
                                targetValue = if (scrollState.canScrollForward) 1f else 0f,
                                animationSpec = if (motionEnabled) motion.fastEffectsSpec() else snap(),
                                label = "verificationScrollDivider",
                            )
                            if (dividerAlpha > 0.01f) {
                                HorizontalDivider(
                                    thickness = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(
                                        alpha = 0.36f * dividerAlpha,
                                    ),
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = innerHorizontalPadding,
                                        end = innerHorizontalPadding,
                                        top = 8.dp,
                                        bottom = innerBottomPadding,
                                    ),
                            ) {
                                VerificationActionFooter(
                                    actionTagPrefix = actionTagPrefix,
                                    confirmLabel = confirmLabel,
                                    cancelLabel = cancelLabel,
                                    confirmIcon = confirmIcon,
                                    destructive = destructive,
                                    canConfirm = canConfirm,
                                    busy = busy,
                                    stacked = stackActions,
                                    palette = palette,
                                    motionEnabled = motionEnabled,
                                    onConfirm = onConfirm,
                                    onDismiss = onDismiss,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerificationDialogHeader(
    title: String,
    icon: ImageVector,
    destructive: Boolean,
    hasError: Boolean,
    busy: Boolean,
    stacked: Boolean,
    motionEnabled: Boolean,
) {
    val emblem: @Composable () -> Unit = {
        VerificationHeroEmblem(
            icon = icon,
            destructive = destructive,
            hasError = hasError,
            busy = busy,
            motionEnabled = motionEnabled,
        )
    }
    val titleText: @Composable (Modifier) -> Unit = { textModifier ->
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            softWrap = true,
            maxLines = Int.MAX_VALUE,
            overflow = TextOverflow.Clip,
            modifier = textModifier.semantics { heading() },
        )
    }

    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            emblem()
            titleText(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            emblem()
            titleText(Modifier.weight(1f))
        }
    }
}

@Composable
private fun VerificationHeroEmblem(
    icon: ImageVector,
    destructive: Boolean,
    hasError: Boolean,
    busy: Boolean,
    motionEnabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val dirSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val morph = remember { Morph(MaterialShapes.Cookie7Sided, MaterialShapes.SoftBurst) }
    val errorActive = hasError && !busy

    val morphProgress = remember { Animatable(if (errorActive) 1f else 0f) }
    val rotation = remember { Animatable(if (errorActive) 16f * dirSign else 0f) }

    LaunchedEffect(errorActive, motionEnabled, dirSign) {
        val targetProgress = if (errorActive) 1f else 0f
        val targetRotation = if (errorActive) 16f * dirSign else 0f
        if (motionEnabled) {
            launch { morphProgress.animateTo(targetProgress, motion.defaultSpatialSpec()) }
            launch { rotation.animateTo(targetRotation, motion.defaultSpatialSpec()) }
        } else {
            morphProgress.snapTo(targetProgress)
            rotation.snapTo(0f)
        }
    }

    val colorSpec: AnimationSpec<Color> = if (motionEnabled) motion.fastEffectsSpec() else snap()
    val targetBg = when {
        errorActive -> colors.error
        destructive -> colors.errorContainer
        else -> colors.primaryContainer
    }
    val targetFg = when {
        errorActive -> colors.onError
        destructive -> colors.onErrorContainer
        else -> colors.onPrimaryContainer
    }
    val containerColor by animateColorAsState(targetBg, colorSpec, label = "verificationEmblemBg")
    val contentColor by animateColorAsState(targetFg, colorSpec, label = "verificationEmblemFg")

    Box(
        modifier = Modifier
            .size(50.dp)
            .graphicsLayer {
                val rot = if (motionEnabled) rotation.value else 0f
                val prog = if (motionEnabled) morphProgress.value else if (errorActive) 1f else 0f
                rotationZ = rot
                shape = MorphPolygonShape(morph, prog)
                clip = true
            }
            .background(if (motionEnabled) containerColor else targetBg),
        contentAlignment = Alignment.Center,
    ) {
        val visualState = when {
            busy -> 2
            errorActive -> 1
            else -> 0
        }
        val activeTint = if (motionEnabled) contentColor else targetFg
        AnimatedContent(
            targetState = visualState,
            transitionSpec = {
                if (!motionEnabled) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (scaleIn(motion.fastSpatialSpec(), initialScale = 0.72f) + fadeIn(motion.fastEffectsSpec()))
                        .togetherWith(
                            scaleOut(motion.fastSpatialSpec(), targetScale = 0.72f) + fadeOut(motion.fastEffectsSpec()),
                        )
                }
            },
            label = "verificationEmblemGlyph",
        ) { state ->
            val counterRotate = Modifier.graphicsLayer {
                rotationZ = if (motionEnabled) -rotation.value else 0f
            }
            when (state) {
                2 -> MonicaLoadingIndicator(
                    modifier = Modifier
                        .size(24.dp)
                        .then(counterRotate),
                    color = activeTint,
                )
                1 -> Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = activeTint,
                    modifier = Modifier
                        .size(24.dp)
                        .then(counterRotate),
                )
                else -> Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = activeTint,
                    modifier = Modifier
                        .size(24.dp)
                        .then(counterRotate),
                )
            }
        }
    }
}

@Composable
private fun VerificationTargetCard(
    targetTitle: String?,
    targetMeta: String?,
    palette: VerificationDialogPalette,
) {
    val colors = MaterialTheme.colorScheme
    val trimmedTitle = targetTitle?.trim().orEmpty()
    val trimmedMeta = targetMeta?.trim().orEmpty()
    if (trimmedTitle.isEmpty() && trimmedMeta.isEmpty()) return

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.panelContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (trimmedTitle.isNotEmpty()) {
                Text(
                    text = trimmedTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    softWrap = true,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (trimmedMeta.isNotEmpty()) {
                Text(
                    text = trimmedMeta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    softWrap = true,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PasswordVerificationSection(
    password: String,
    onPasswordChange: (String) -> Unit,
    passwordLabel: String,
    errorMessage: String?,
    errorTrigger: Int,
    hasError: Boolean,
    busy: Boolean,
    canConfirm: Boolean,
    showBiometric: Boolean,
    biometricLabel: String,
    onBiometricClick: () -> Unit,
    showPasswordDescription: String,
    hidePasswordDescription: String,
    palette: VerificationDialogPalette,
    compactField: Boolean,
    motionEnabled: Boolean,
    reduceAnimations: Boolean,
    onSubmit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    var passwordVisible by remember { mutableStateOf(false) }
    var consumedEnterDown by remember { mutableStateOf(false) }

    val connectedToBiometric = showBiometric && !hasError
    val cornerSpec: AnimationSpec<Dp> = if (motionEnabled) motion.fastSpatialSpec() else snap()
    val colorSpec: AnimationSpec<Color> = if (motionEnabled) motion.fastEffectsSpec() else snap()

    val topRadius by animateDpAsState(
        targetValue = if (focused || hasError) 16.dp else 22.dp,
        animationSpec = cornerSpec,
        label = "verificationPasswordTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            connectedToBiometric -> 6.dp
            focused || hasError -> 16.dp
            else -> 22.dp
        },
        animationSpec = cornerSpec,
        label = "verificationPasswordBottomRadius",
    )
    val fieldShape = RoundedCornerShape(
        topStart = topRadius.coerceAtLeast(0.dp),
        topEnd = topRadius.coerceAtLeast(0.dp),
        bottomStart = bottomRadius.coerceAtLeast(0.dp),
        bottomEnd = bottomRadius.coerceAtLeast(0.dp),
    )

    val targetContainer = when {
        hasError -> colors.errorContainer
        focused -> palette.fieldFocusedContainer
        else -> palette.panelContainer
    }
    val targetBorderColor = when {
        hasError -> colors.error
        focused -> colors.primary
        else -> palette.fieldIdleBorder
    }
    val targetBorderWidth = if (hasError || focused) 1.5.dp else 1.dp

    val containerColor by animateColorAsState(targetContainer, colorSpec, label = "verificationFieldBg")
    val borderColor by animateColorAsState(targetBorderColor, colorSpec, label = "verificationFieldBorder")

    // Trigger damped horizontal error shake whenever errorMessage newly appears or errorTrigger bumps.
    var shakeCount by remember { mutableIntStateOf(0) }
    var previousError by remember { mutableStateOf(errorMessage) }
    var previousTrigger by remember { mutableIntStateOf(errorTrigger) }
    LaunchedEffect(errorMessage, errorTrigger) {
        val newlyErrored = !errorMessage.isNullOrBlank() && errorMessage != previousError
        val triggerAdvanced = errorTrigger > previousTrigger && !errorMessage.isNullOrBlank()
        previousError = errorMessage
        previousTrigger = errorTrigger
        if (newlyErrored || triggerAdvanced) {
            shakeCount++
        }
    }
    val shakeOffset by rememberErrorShakeOffset(
        shakeTrigger = shakeCount,
        reduceAnimations = reduceAnimations,
    )

    val keyboardOptions = remember {
        KeyboardOptions(
            keyboardType = KeyboardType.Password,
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = if (motionEnabled) (shakeOffset * 0.65f).dp.toPx() else 0f
                },
            shape = fieldShape,
            color = if (motionEnabled) containerColor else targetContainer,
            border = BorderStroke(
                width = targetBorderWidth,
                color = if (motionEnabled) borderColor else targetBorderColor,
            ),
        ) {
            TextField(
                value = password,
                onValueChange = { if (!busy) onPasswordChange(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("monica_verification_password")
                    .onPreviewKeyEvent { event ->
                        val isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter
                        val hasModifier = event.isShiftPressed || event.isCtrlPressed ||
                            event.isAltPressed || event.isMetaPressed
                        if (!isEnter || hasModifier) return@onPreviewKeyEvent false
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                consumedEnterDown = true
                                if (canConfirm) onSubmit()
                                true
                            }
                            KeyEventType.KeyUp -> {
                                val wasDown = consumedEnterDown
                                consumedEnterDown = false
                                wasDown
                            }
                            else -> false
                        }
                    },
                enabled = !busy,
                singleLine = true,
                isError = hasError,
                interactionSource = interactions,
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = keyboardOptions,
                keyboardActions = KeyboardActions(
                    onDone = { if (canConfirm) onSubmit() },
                ),
                textStyle = MaterialTheme.typography.bodyLarge,
                label = {
                    Text(
                        text = passwordLabel,
                        style = if (compactField && !focused && password.isEmpty()) {
                            MaterialTheme.typography.bodyMedium
                        } else {
                            LocalTextStyle.current
                        },
                        softWrap = true,
                        maxLines = 2,
                        overflow = TextOverflow.Clip,
                    )
                },
                leadingIcon = {
                    PasswordLeadingLockBadge(
                        focused = focused,
                        hasError = hasError,
                        compact = compactField,
                        motionEnabled = motionEnabled,
                    )
                },
                trailingIcon = {
                    val toggleDesc = if (passwordVisible) hidePasswordDescription else showPasswordDescription
                    DesktopTooltip(toggleDesc) {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            enabled = !busy,
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    MonicaIcons.Action.visibility
                                } else {
                                    MonicaIcons.Action.visibilityOff
                                },
                                contentDescription = toggleDesc,
                                tint = when {
                                    busy -> colors.onSurfaceVariant.copy(alpha = 0.38f)
                                    hasError -> colors.onErrorContainer
                                    else -> colors.onSurfaceVariant
                                },
                            )
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    focusedTextColor = colors.onSurface,
                    unfocusedTextColor = colors.onSurface,
                    disabledTextColor = colors.onSurface.copy(alpha = 0.50f),
                    errorTextColor = colors.onErrorContainer,
                    focusedLabelColor = colors.primary,
                    unfocusedLabelColor = colors.onSurfaceVariant,
                    disabledLabelColor = colors.onSurfaceVariant.copy(alpha = 0.50f),
                    errorLabelColor = colors.error,
                    cursorColor = colors.primary,
                    errorCursorColor = colors.error,
                ),
            )
        }

        // Preserve the connected seam in layout so the centered dialog expands smoothly without a 1-frame dip.
        if (showBiometric) {
            Spacer(modifier = Modifier.height(3.dp))
        }

        VerificationErrorReveal(
            errorMessage = errorMessage,
            hasError = hasError,
            topSpacing = if (showBiometric) 5.dp else 8.dp,
            bottomSpacing = if (showBiometric) 8.dp else 0.dp,
            reduceAnimations = reduceAnimations,
        )

        if (showBiometric) {
            BiometricVerificationTile(
                label = biometricLabel,
                busy = busy,
                connectedTop = !hasError,
                motionEnabled = motionEnabled,
                onClick = onBiometricClick,
            )
        }
    }
}

@Composable
private fun PasswordLeadingLockBadge(
    focused: Boolean,
    hasError: Boolean,
    compact: Boolean,
    motionEnabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val colorSpec: AnimationSpec<Color> = if (motionEnabled) motion.fastEffectsSpec() else snap()

    if (compact) {
        val targetTint = when {
            hasError -> colors.error
            focused -> colors.primary
            else -> colors.onSurfaceVariant
        }
        val tint by animateColorAsState(targetTint, colorSpec, label = "verificationLockCompactTint")
        Icon(
            imageVector = MonicaIcons.Navigation.passwords,
            contentDescription = null,
            tint = if (motionEnabled) tint else targetTint,
            modifier = Modifier.size(20.dp),
        )
        return
    }

    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie6Sided) }
    val active = focused || hasError
    val progress = remember { Animatable(if (active) 1f else 0f) }
    LaunchedEffect(active, motionEnabled) {
        val target = if (active) 1f else 0f
        if (motionEnabled) {
            progress.animateTo(target, motion.fastSpatialSpec())
        } else {
            progress.snapTo(target)
        }
    }

    val targetBg = when {
        hasError -> colors.error
        focused -> colors.primary
        else -> colors.surfaceContainerHighest
    }
    val targetFg = when {
        hasError -> colors.onError
        focused -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    val badgeBg by animateColorAsState(targetBg, colorSpec, label = "verificationLockBadgeBg")
    val badgeFg by animateColorAsState(targetFg, colorSpec, label = "verificationLockBadgeFg")

    Box(
        modifier = Modifier
            .padding(start = 6.dp)
            .size(32.dp)
            .graphicsLayer {
                val p = if (motionEnabled) progress.value else if (active) 1f else 0f
                shape = MorphPolygonShape(morph, p)
                clip = true
            }
            .background(if (motionEnabled) badgeBg else targetBg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MonicaIcons.Navigation.passwords,
            contentDescription = null,
            tint = if (motionEnabled) badgeFg else targetFg,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun VerificationErrorReveal(
    errorMessage: String?,
    hasError: Boolean,
    topSpacing: Dp,
    bottomSpacing: Dp,
    reduceAnimations: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    var retainedError by remember { mutableStateOf(errorMessage.orEmpty()) }
    if (hasError) {
        retainedError = errorMessage.orEmpty()
    }

    MonicaSmoothHeightReveal(
        visible = hasError,
        reduceAnimations = reduceAnimations,
        modifier = Modifier.fillMaxWidth(),
    ) {
        val displayMessage = if (hasError) errorMessage.orEmpty() else retainedError
        if (displayMessage.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 6.dp,
                        end = 6.dp,
                        top = topSpacing,
                        bottom = bottomSpacing,
                    )
                    .then(
                        if (hasError) {
                            Modifier
                                .semantics(mergeDescendants = true) {
                                    liveRegion = LiveRegionMode.Polite
                                }
                                .testTag("monica_verification_error")
                        } else {
                            Modifier
                        },
                    ),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(16.dp),
                )
                Text(
                    text = displayMessage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.error,
                    softWrap = true,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BiometricVerificationTile(
    label: String,
    busy: Boolean,
    connectedTop: Boolean,
    motionEnabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()

    val cornerSpec: AnimationSpec<Dp> = if (motionEnabled) motion.fastSpatialSpec() else snap()
    val colorSpec: AnimationSpec<Color> = if (motionEnabled) motion.fastEffectsSpec() else snap()

    val topRadius by animateDpAsState(
        targetValue = when {
            pressed && motionEnabled -> 14.dp
            connectedTop -> 6.dp
            else -> 18.dp
        },
        animationSpec = cornerSpec,
        label = "verificationBiometricTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = if (pressed && motionEnabled) 14.dp else 22.dp,
        animationSpec = cornerSpec,
        label = "verificationBiometricBottomRadius",
    )

    val targetContainer = when {
        busy -> colors.surfaceContainerHighest.copy(alpha = 0.65f)
        hovered -> lerp(colors.secondaryContainer, colors.primary, 0.08f)
        else -> colors.secondaryContainer
    }
    val targetContent = if (busy) {
        colors.onSurface.copy(alpha = 0.38f)
    } else {
        colors.onSecondaryContainer
    }
    val containerColor by animateColorAsState(targetContainer, colorSpec, label = "verificationBiometricBg")
    val contentColor by animateColorAsState(targetContent, colorSpec, label = "verificationBiometricFg")

    Surface(
        onClick = onClick,
        enabled = !busy,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(
            topStart = topRadius.coerceAtLeast(0.dp),
            topEnd = topRadius.coerceAtLeast(0.dp),
            bottomStart = bottomRadius.coerceAtLeast(0.dp),
            bottomEnd = bottomRadius.coerceAtLeast(0.dp),
        ),
        color = if (motionEnabled) containerColor else targetContainer,
        contentColor = if (motionEnabled) contentColor else targetContent,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("monica_verification_biometric"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialShapes.Clover4Leaf.toShape(),
                color = if (busy) {
                    colors.onSurface.copy(alpha = 0.10f)
                } else {
                    colors.primary
                },
                contentColor = if (busy) {
                    colors.onSurface.copy(alpha = 0.38f)
                } else {
                    colors.onPrimary
                },
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = MonicaIcons.Field.biometric,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                overflow = TextOverflow.Clip,
                modifier = Modifier.weight(1f),
            )

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun VerificationActionFooter(
    actionTagPrefix: String,
    confirmLabel: String,
    cancelLabel: String,
    confirmIcon: ImageVector?,
    destructive: Boolean,
    canConfirm: Boolean,
    busy: Boolean,
    stacked: Boolean,
    palette: VerificationDialogPalette,
    motionEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val buttonPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val cancelColors = ButtonDefaults.filledTonalButtonColors(
        containerColor = palette.cancelContainer,
        contentColor = colors.onSurface,
        disabledContainerColor = colors.onSurface.copy(alpha = 0.08f),
        disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
    )
    val busyContentColor = if (destructive) colors.onErrorContainer else colors.onPrimaryContainer
    val confirmColors = ButtonDefaults.buttonColors(
        containerColor = if (destructive) colors.error else colors.primary,
        contentColor = if (destructive) colors.onError else colors.onPrimary,
        disabledContainerColor = when {
            !busy -> colors.onSurface.copy(alpha = 0.12f)
            destructive -> colors.errorContainer
            else -> colors.primaryContainer
        },
        disabledContentColor = if (busy) busyContentColor else colors.onSurface.copy(alpha = 0.38f),
    )

    MonicaEqualActionButtons(
        stacked = stacked,
        spacing = 10.dp,
        minButtonHeight = 46.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        val cancelContent: @Composable () -> Unit = {
            Text(
                text = cancelLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                overflow = TextOverflow.Clip,
            )
        }
        if (motionEnabled) {
            FilledTonalButton(
                onClick = { if (!busy) onDismiss() },
                enabled = !busy,
                shapes = ButtonDefaults.shapes(),
                colors = cancelColors,
                contentPadding = buttonPadding,
                modifier = Modifier.testTag("${actionTagPrefix}_cancel"),
            ) { cancelContent() }
        } else {
            FilledTonalButton(
                onClick = { if (!busy) onDismiss() },
                enabled = !busy,
                shape = CircleShape,
                colors = cancelColors,
                contentPadding = buttonPadding,
                modifier = Modifier.testTag("${actionTagPrefix}_cancel"),
            ) { cancelContent() }
        }

        val confirmContent: @Composable () -> Unit = {
            if (busy) {
                MonicaLoadingIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .clearAndSetSemantics {},
                    color = busyContentColor,
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (confirmIcon != null) {
                Icon(
                    imageVector = confirmIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = confirmLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = Int.MAX_VALUE,
                overflow = TextOverflow.Clip,
            )
        }
        if (motionEnabled) {
            Button(
                onClick = { if (canConfirm) onConfirm() },
                enabled = canConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = confirmColors,
                contentPadding = buttonPadding,
                modifier = Modifier.testTag("${actionTagPrefix}_confirm"),
            ) { confirmContent() }
        } else {
            Button(
                onClick = { if (canConfirm) onConfirm() },
                enabled = canConfirm,
                shape = CircleShape,
                colors = confirmColors,
                contentPadding = buttonPadding,
                modifier = Modifier.testTag("${actionTagPrefix}_confirm"),
            ) { confirmContent() }
        }
    }
}
