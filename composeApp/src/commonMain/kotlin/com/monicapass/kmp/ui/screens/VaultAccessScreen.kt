package com.monicapass.kmp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().testTag("vault_access_screen")) {
        val compactDesktopHeight = desktop && maxHeight < 420.dp
        val compact = maxHeight < 540.dp
        Column(
            modifier = Modifier.align(Alignment.Center)
                .widthIn(max = 432.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (compact) 16.dp else 32.dp)
                .testTag("vault_access_form"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!compactDesktopHeight) {
                VaultAccessMark(compact, isBusy, activeError != null, confirming)
                Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            }
            Text(
                stringResource(Res.string.app_name),
                style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text(
                stringResource(when {
                    vaultExists -> Res.string.enter_master_password
                    confirming -> Res.string.confirm_master_password
                    else -> Res.string.setup_master_password
                }),
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!vaultExists && !confirming) {
                Text(tooShort, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (!vaultExists && !compactDesktopHeight) SetupSteps(confirming, motionEnabled)
            Spacer(Modifier.height(if (compact) 16.dp else 32.dp))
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
                borderless = desktop,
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
            Spacer(Modifier.height(12.dp))
            VaultAccessActions(
                submitLabel = stringResource(when {
                    vaultExists -> Res.string.unlock
                    confirming -> Res.string.confirm
                    else -> Res.string.set_up_password
                }),
                biometricLabel = if (vaultExists && biometricAvailable) {
                    biometricLabel ?: stringResource(Res.string.use_biometric)
                } else null,
                canSubmit = canSubmit,
                busy = isBusy,
                showProgress = isBusy && compactDesktopHeight,
                onSubmit = ::submit,
                onBiometricUnlock = onBiometricUnlock,
            )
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
            if (vaultExists && onForgotPassword != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onForgotPassword, enabled = !isBusy,
                    modifier = Modifier.testTag("vault_access_forgot_password")) {
                    Text(stringResource(Res.string.forgot_password))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VaultAccessMark(compact: Boolean, busy: Boolean, error: Boolean, confirming: Boolean) {
    val colors = MaterialTheme.colorScheme
    val height = if (compact) 64.dp else 96.dp
    Box(Modifier.height(height), contentAlignment = Alignment.Center) {
        when {
            busy -> MonicaLoadingIndicator(Modifier.size(height * 0.6f), color = colors.primary)
            error || confirming -> MonicaMorphingMedallion(
                icon = if (error) Icons.Default.ErrorOutline else MonicaIcons.Action.check,
                active = true,
                containerColor = if (error) colors.errorContainer else colors.tertiaryContainer,
                contentColor = if (error) colors.onErrorContainer else colors.onTertiaryContainer,
                activePolygon = if (error) MaterialShapes.SoftBurst else MaterialShapes.Sunny,
                size = height * 0.9f,
                iconSize = height * 0.42f,
                rotationDegrees = 0f,
            )
            else -> MonicaBrandIcon(Modifier.height(height).aspectRatio(726f / 622f).testTag("vault_access_logo"))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupSteps(confirming: Boolean, motionEnabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(2) { step ->
            val selected = (step == 1) == confirming
            val width by animateDpAsState(if (selected) 32.dp else 10.dp,
                if (motionEnabled) motion.fastSpatialSpec() else snap(), label = "setupStepWidth")
            val color by animateColorAsState(if (selected) colors.primary else colors.surfaceContainerHighest,
                if (motionEnabled) motion.fastEffectsSpec() else snap(), label = "setupStepColor")
            Box(Modifier.width(width).height(7.dp).clip(CircleShape).background(color))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VaultAccessActions(
    submitLabel: String,
    biometricLabel: String?,
    canSubmit: Boolean,
    busy: Boolean,
    showProgress: Boolean,
    onSubmit: () -> Unit,
    onBiometricUnlock: () -> Unit,
) {
    val style = MaterialTheme.typography.titleSmall
    val padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val submit: @Composable (Modifier, ButtonShapes) -> Unit = { modifier, shapes ->
        Button(onClick = onSubmit, enabled = canSubmit, shapes = shapes, contentPadding = padding,
            modifier = modifier.heightIn(min = 54.dp).testTag("vault_access_submit")) {
            Text(submitLabel, style = style, textAlign = TextAlign.Center)
            Spacer(Modifier.width(8.dp))
            if (showProgress) MonicaLoadingIndicator(Modifier.size(20.dp))
            else Icon(MonicaIcons.Navigation.forward, null, Modifier.size(20.dp))
        }
    }
    if (biometricLabel == null) {
        submit(Modifier.fillMaxWidth(), ButtonDefaults.shapes())
        return
    }
    val biometric: @Composable (Modifier, ButtonShapes) -> Unit = { modifier, shapes ->
        FilledTonalButton(onClick = onBiometricUnlock, enabled = !busy, shapes = shapes, contentPadding = padding,
            modifier = modifier.heightIn(min = 54.dp).testTag("vault_access_biometric")) {
            Icon(MonicaIcons.Field.biometric, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(biometricLabel, style = style, textAlign = TextAlign.Center)
        }
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Include both insets, icon, gap and rounding before joining translated labels.
        val chrome = with(LocalDensity.current) { (16.dp * 2 + 20.dp + 8.dp).roundToPx() + 2 }
        val primaryWidth = measurer.measure(submitLabel, style, maxLines = 1).size.width + chrome
        val secondaryWidth = measurer.measure(biometricLabel, style, maxLines = 1).size.width + chrome
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween
        val remaining = constraints.maxWidth - with(LocalDensity.current) { gap.roundToPx() } - primaryWidth - secondaryWidth
        if (remaining >= 0) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                submit(Modifier.weight(primaryWidth + remaining / 2f), ButtonDefaults.shapes(
                    ButtonGroupDefaults.connectedLeadingButtonShape, ButtonGroupDefaults.connectedLeadingButtonPressShape))
                biometric(Modifier.weight(secondaryWidth + remaining / 2f), ButtonDefaults.shapes(
                    ButtonGroupDefaults.connectedTrailingButtonShape, ButtonGroupDefaults.connectedTrailingButtonPressShape))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                submit(Modifier.fillMaxWidth(), ButtonDefaults.shapes())
                biometric(Modifier.fillMaxWidth(), ButtonDefaults.shapes())
            }
        }
    }
}
