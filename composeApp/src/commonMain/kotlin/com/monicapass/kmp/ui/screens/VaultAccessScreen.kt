package com.monicapass.kmp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.MonicaBrandIcon
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.MonicaSmoothHeightReveal
import com.monicapass.kmp.ui.components.rememberErrorShakeOffset
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A candidate-confirming Enter must not become an authentication request on key release. */
internal class VaultPasswordEnterPolicy {
    private var candidateEnter = false
    fun keyDown(value: TextFieldValue): Boolean {
        candidateEnter = candidateEnter || value.composition != null
        return !candidateEnter
    }
    fun keyUp(value: TextFieldValue, submit: () -> Unit): Boolean {
        val candidate = candidateEnter || value.composition != null
        candidateEnter = false
        if (candidate) return false
        submit()
        return true
    }
    fun allowsImeAction(value: TextFieldValue): Boolean = !candidateEnter && value.composition == null
}

/** Migration of AuthComponents.PasswordVerificationContent, including its two-step setup. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VaultAccessScreen(
    vaultExists: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onInputChanged: () -> Unit,
    onUnlock: (String) -> Unit,
    biometricAvailable: Boolean = false,
    onBiometricUnlock: () -> Unit = {},
    onCreateVault: (String, String) -> Unit,
    onForgotPassword: (() -> Unit)? = null,
    biometricLabel: String? = null,
    autoBiometricPrompt: Boolean = true,
) {
    var passwordValue by remember(vaultExists) { mutableStateOf(TextFieldValue()) }
    var confirmationValue by remember(vaultExists) { mutableStateOf(TextFieldValue()) }
    var confirming by remember(vaultExists) { mutableStateOf(false) }
    var visible by remember(vaultExists, confirming) { mutableStateOf(false) }
    var localError by remember(vaultExists) { mutableStateOf<String?>(null) }
    var biometricAttempted by remember(vaultExists) { mutableStateOf(false) }
    val mismatch = stringResource(Res.string.error_passwords_not_match)
    val tooShort = stringResource(Res.string.password_min_6_digits)
    val unsupported = stringResource(Res.string.error_password_contains_unsupported_characters)
    val input = if (confirming) confirmationValue else passwordValue
    val password = passwordValue.text
    val confirmation = confirmationValue.text
    val enterPolicy = remember(vaultExists, confirming) { VaultPasswordEnterPolicy() }
    val inputLabel = stringResource(if (confirming) Res.string.confirm_master_password else Res.string.master_password)
    val canSubmit = !isBusy && input.text.isNotEmpty() && input.composition == null
    fun submit() {
        if (!canSubmit) return
        if (vaultExists) onUnlock(password)
        else if (!confirming) { confirming = true; localError = null }
        else when {
            password.length < 3 -> { localError = tooShort; confirmationValue = TextFieldValue(); confirming = false }
            password != confirmation -> { localError = mismatch; confirmationValue = TextFieldValue(); confirming = false }
            else -> onCreateVault(password, confirmation)
        }
    }
    LaunchedEffect(vaultExists, biometricAvailable, autoBiometricPrompt, isBusy) {
        if (vaultExists && biometricAvailable && autoBiometricPrompt && !isBusy && !biometricAttempted) {
            biometricAttempted = true
            onBiometricUnlock()
        }
    }
    PlatformBackHandler(!vaultExists && confirming && !isBusy) { confirming = false; confirmationValue = TextFieldValue(); localError = null }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val resumed = com.monicapass.kmp.ui.platform.LocalAppResumed.current
    LaunchedEffect(resumed) { if (desktop && !resumed) visible = false }
    val desktopUnlock = desktop && vaultExists
    val colors = MaterialTheme.colorScheme
    val motionEnabled = materialMotionEnabled()
    val activeError = localError ?: errorMessage
    var retainedError by remember(vaultExists) { mutableStateOf(activeError.orEmpty()) }
    var errorShakeCount by remember(vaultExists) { mutableIntStateOf(0) }
    if (activeError != null) retainedError = activeError
    LaunchedEffect(activeError) {
        if (activeError != null) errorShakeCount++
    }
    val shakeOffset by rememberErrorShakeOffset(errorShakeCount)
    val isDark = colors.surface.luminance() < 0.5f
    val desktopCardColor = if (isDark) colors.surfaceContainer else colors.surfaceContainerLow
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().testTag("vault_access_screen")) {
        val availableHeight = maxHeight
        val compactDesktopHeight = desktop && availableHeight < 420.dp
        if (desktop && !compactDesktopHeight && maxWidth >= 560.dp) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-72).dp, y = (-64).dp)
                    .size(220.dp)
                    .clip(MaterialShapes.SoftBurst.toShape())
                    .background(colors.primaryContainer.copy(alpha = if (isDark) 0.18f else 0.34f)),
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 64.dp, y = 64.dp)
                    .size(200.dp)
                    .clip(MaterialShapes.Clover4Leaf.toShape())
                    .background(colors.tertiaryContainer.copy(alpha = if (isDark) 0.16f else 0.30f)),
            )
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = availableHeight).padding(if (desktop && !compactDesktopHeight) 32.dp else if (desktop) 12.dp else 0.dp),
                contentAlignment = Alignment.Center,
            ) {
                val formContent: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (compactDesktopHeight) 20.dp else 36.dp,
                                vertical = if (compactDesktopHeight) 18.dp else 36.dp,
                            )
                            .testTag("vault_access_form"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (!compactDesktopHeight) {
                            Box(contentAlignment = Alignment.Center) {
                                if (desktop) {
                                    Surface(
                                        modifier = Modifier.size(98.dp),
                                        shape = MaterialShapes.SoftBurst.toShape(),
                                        color = when {
                                            activeError != null -> colors.errorContainer.copy(alpha = 0.45f)
                                            confirming -> colors.tertiaryContainer.copy(alpha = 0.48f)
                                            else -> colors.primaryContainer.copy(alpha = 0.42f)
                                        },
                                    ) {}
                                }
                                MonicaMorphingMedallion(
                                    icon = if (activeError != null) Icons.Default.ErrorOutline else MonicaIcons.Action.check,
                                    idleContent = {
                                        MonicaBrandIcon(Modifier.size(if (desktop) 54.dp else 48.dp).testTag("vault_access_logo"))
                                    },
                                    active = activeError != null || confirming,
                                    containerColor = when {
                                        activeError != null -> colors.errorContainer
                                        confirming -> colors.tertiaryContainer
                                        else -> colors.primaryContainer
                                    },
                                    contentColor = when {
                                        activeError != null -> colors.onErrorContainer
                                        confirming -> colors.onTertiaryContainer
                                        else -> colors.onPrimaryContainer
                                    },
                                    idlePolygon = if (desktop) MaterialShapes.Cookie9Sided else MaterialShapes.Cookie7Sided,
                                    activePolygon = if (activeError != null) MaterialShapes.SoftBurst else MaterialShapes.Sunny,
                                    busy = isBusy,
                                    size = if (desktop) 72.dp else 64.dp,
                                    iconSize = 30.dp,
                                    rotationDegrees = if (activeError != null) -18f else 22f,
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                        Text(
                            stringResource(Res.string.app_name),
                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                            color = colors.onSurface,
                        )
                        Text(
                            stringResource(when {
                                vaultExists -> Res.string.enter_master_password
                                confirming -> Res.string.confirm_master_password
                                else -> Res.string.setup_master_password
                            }),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(
                                top = 8.dp,
                                bottom = if (desktopUnlock) 0.dp else 8.dp,
                            ),
                        )
                        if (!vaultExists && !confirming) {
                            if (desktop && !compactDesktopHeight) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                ) {
                                    Text(
                                        tooShort,
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            } else {
                                Text(
                                    tooShort,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        if (desktop && !vaultExists && !compactDesktopHeight) {
                            Spacer(Modifier.height(14.dp))
                            val spatialSpec = if (motionEnabled) MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>() else snap()
                            val effectSpec = if (motionEnabled) MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>() else snap()
                            val step1Width by animateDpAsState(if (!confirming) 32.dp else 12.dp, spatialSpec, label = "vaultStep1Width")
                            val step2Width by animateDpAsState(if (confirming) 32.dp else 12.dp, spatialSpec, label = "vaultStep2Width")
                            val step1Color by animateColorAsState(
                                if (!confirming) colors.primary else colors.primary.copy(alpha = 0.45f),
                                effectSpec,
                                label = "vaultStep1Color",
                            )
                            val step2Color by animateColorAsState(
                                if (confirming) colors.primary else colors.surfaceContainerHighest,
                                effectSpec,
                                label = "vaultStep2Color",
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(if (motionEnabled) step1Width else if (!confirming) 32.dp else 12.dp)
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(if (motionEnabled) step1Color else if (!confirming) colors.primary else colors.primary.copy(alpha = 0.45f)),
                                )
                                Box(
                                    Modifier
                                        .width(if (motionEnabled) step2Width else if (confirming) 32.dp else 12.dp)
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(if (motionEnabled) step2Color else if (confirming) colors.primary else colors.surfaceContainerHighest),
                                )
                            }
                        }
                        Spacer(Modifier.height(if (compactDesktopHeight) 14.dp else 24.dp))
                        MasterPasswordInput(
                            value = input,
                            onValueChange = { updated, unsupportedInput ->
                                if (confirming) confirmationValue = updated else passwordValue = updated
                                if (updated.text != input.text || unsupportedInput) {
                                    localError = if (unsupportedInput) unsupported else null
                                    onInputChanged()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationX = if (motionEnabled) shakeOffset.dp.toPx() else 0f }
                                .testTag("vault_access_password"),
                            label = inputLabel,
                            enabled = !isBusy,
                            visible = visible && (!desktop || resumed),
                            onToggleVisibility = { visible = !visible },
                            onSubmit = ::submit,
                            enterPolicy = enterPolicy,
                            imeAction = if (!vaultExists && !confirming) ImeAction.Next else ImeAction.Done,
                            borderless = desktopUnlock,
                        )
                        MonicaSmoothHeightReveal(visible = activeError != null) {
                            val shownError = activeError ?: retainedError
                            val errorModifier = if (activeError != null) Modifier else Modifier.clearAndSetSemantics {}
                            Box(errorModifier.fillMaxWidth()) {
                                if (desktop && !compactDesktopHeight) {
                                    DesktopInlineBanner(
                                        icon = Icons.Default.ErrorOutline,
                                        message = shownError,
                                        tone = DesktopBannerTone.ERROR,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                } else {
                                    Text(
                                        shownError,
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                        color = colors.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(if (compactDesktopHeight) 14.dp else 20.dp))
                        Button(
                            onClick = ::submit,
                            enabled = canSubmit,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("vault_access_submit"),
                        ) {
                            if (isBusy) MonicaLoadingIndicator(Modifier.size(22.dp), color = colors.onPrimary)
                            else Text(stringResource(when {
                                vaultExists -> Res.string.unlock
                                confirming -> Res.string.confirm
                                else -> Res.string.set_up_password
                            }))
                        }
                        if (desktop && !vaultExists && confirming) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = { confirming = false; confirmationValue = TextFieldValue(); localError = null },
                                enabled = !isBusy,
                            ) {
                                Icon(MonicaIcons.Navigation.back, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.back))
                            }
                        }
                        if (vaultExists && biometricAvailable) {
                            Spacer(Modifier.height(10.dp))
                            FilledTonalButton(
                                onClick = onBiometricUnlock,
                                enabled = !isBusy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_access_biometric"),
                            ) {
                                Icon(MonicaIcons.Field.biometric, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(biometricLabel ?: stringResource(Res.string.use_biometric))
                            }
                        }
                        if (vaultExists && onForgotPassword != null) {
                            if (desktop && !compactDesktopHeight) {
                                Spacer(Modifier.height(16.dp))
                                HorizontalDivider(color = desktopHairlineColor())
                                Spacer(Modifier.height(8.dp))
                            } else {
                                Spacer(Modifier.height(10.dp))
                            }
                            TextButton(
                                onClick = onForgotPassword,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("vault_access_forgot_password"),
                            ) {
                                Text(stringResource(Res.string.forgot_password))
                            }
                        }
                    }
                }
                if (desktop && !compactDesktopHeight) {
                    Surface(
                        shape = RoundedCornerShape(32.dp),
                        color = desktopCardColor,
                    ) {
                        formContent()
                    }
                } else {
                    formContent()
                }
            }
        }
    }
}
