package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.icons.MonicaIcons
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
    val desktopUnlock = desktop && vaultExists
    val colors = MaterialTheme.colorScheme
    val ambientBackdrop = if (desktop) {
        Modifier.drawBehind {
            val radius = maxOf(size.width, size.height) * 0.65f
            if (radius > 0f) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.primaryContainer.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = radius,
                    ),
                )
            }
        }
    } else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().then(ambientBackdrop).imePadding().testTag("vault_access_screen")) {
        val availableHeight = maxHeight
        val compactDesktopHeight = desktop && availableHeight < 420.dp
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
                            .padding(if (compactDesktopHeight) 20.dp else 32.dp)
                            .testTag("vault_access_form"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (!compactDesktopHeight) {
                            Surface(
                                modifier = Modifier.size(if (desktop) 68.dp else 64.dp),
                                shape = if (desktop) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(22.dp),
                                color = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(30.dp))
                                }
                            }
                            Spacer(Modifier.height(if (desktop) 16.dp else 18.dp))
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
                                bottom = if (desktopUnlock) 0.dp else 12.dp,
                            ),
                        )
                        if (!vaultExists && !confirming) Text(
                            tooShort,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(if (compactDesktopHeight) 16.dp else 24.dp))
                        MasterPasswordInput(
                            value = input,
                            onValueChange = { updated, unsupportedInput ->
                                if (confirming) confirmationValue = updated else passwordValue = updated
                                if (updated.text != input.text || unsupportedInput) {
                                    localError = if (unsupportedInput) unsupported else null
                                    onInputChanged()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("vault_access_password"),
                            label = inputLabel,
                            enabled = !isBusy,
                            visible = visible,
                            onToggleVisibility = { visible = !visible },
                            onSubmit = ::submit,
                            enterPolicy = enterPolicy,
                            imeAction = if (!vaultExists && !confirming) ImeAction.Next else ImeAction.Done,
                            borderless = desktopUnlock,
                        )
                        (localError ?: errorMessage)?.let {
                            Text(
                                it,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                color = colors.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = ::submit,
                            enabled = canSubmit,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("vault_access_submit"),
                        ) {
                            if (isBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                            else Text(stringResource(when {
                                vaultExists -> Res.string.unlock
                                confirming -> Res.string.confirm
                                else -> Res.string.set_up_password
                            }))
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
                            Spacer(Modifier.height(12.dp))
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
                        color = colors.surfaceContainerLow,
                        border = desktopCardBorder(),
                        shadowElevation = 2.dp,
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
