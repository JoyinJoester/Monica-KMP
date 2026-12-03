package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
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
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().testTag("vault_access_screen")) {
        val availableHeight = maxHeight
        val useCard = isDesktopUi && maxWidth >= 600.dp
        val form: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(if (useCard) 32.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ExpressiveEmblem(
                    polygon = ExpressiveShapeTokens.Cookie12, activePolygon = ExpressiveShapeTokens.SoftBurst,
                    active = isBusy || input.text.isNotEmpty(), size = 68.dp,
                    containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) { Icon(MonicaIcons.Field.security, null, Modifier.size(30.dp)) }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
                Text(stringResource(when { vaultExists -> Res.string.enter_master_password; confirming -> Res.string.confirm_master_password; else -> Res.string.setup_master_password }),
                    style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
                if (!vaultExists && !confirming) Text(tooShort, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                MasterPasswordInput(value = input, onValueChange = { updated, unsupportedInput ->
                    if (confirming) confirmationValue = updated else passwordValue = updated
                    if (updated.text != input.text || unsupportedInput) { localError = if (unsupportedInput) unsupported else null; onInputChanged() }
                }, modifier = Modifier.fillMaxWidth().testTag("vault_access_password"), label = inputLabel,
                    enabled = !isBusy, visible = visible, onToggleVisibility = { visible = !visible },
                    onSubmit = ::submit, enterPolicy = enterPolicy, imeAction = if (!vaultExists && !confirming) ImeAction.Next else ImeAction.Done)
                (localError ?: errorMessage)?.let { Text(it, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(24.dp))
                Button(onClick = ::submit, enabled = canSubmit, shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).desktopPointerHand(canSubmit).testTag("vault_access_submit")) {
                    if (isBusy) MonicaExpressiveLoader(size = 22.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Text(stringResource(when { vaultExists -> Res.string.unlock; confirming -> Res.string.confirm; else -> Res.string.set_up_password }))
                }
                if (vaultExists && biometricAvailable) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onBiometricUnlock, enabled = !isBusy, shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).desktopPointerHand(!isBusy).testTag("vault_access_biometric")) {
                        Icon(MonicaIcons.Field.biometric, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(biometricLabel ?: stringResource(Res.string.use_biometric))
                    }
                }
                if (vaultExists && onForgotPassword != null) {
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onForgotPassword, enabled = !isBusy, modifier = Modifier.desktopPointerHand(!isBusy).testTag("vault_access_forgot_password")) {
                        Text(stringResource(Res.string.forgot_password))
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = 484.dp).fillMaxWidth().heightIn(min = availableHeight).padding(if (useCard) 24.dp else 32.dp), contentAlignment = Alignment.Center) {
                if (useCard) Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)), tonalElevation = 0.dp) { form() }
                else form()
            }
        }
        DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}
