package com.monicapass.kmp.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.monicapass.kmp.ui.platform.LocalAppResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun PlatformAutofillSettings(browserBridgeAvailable: Boolean) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AutofillManager::class.java) }
    val resumed = LocalAppResumed.current
    val status by produceState<Pair<Boolean, Boolean>?>(null, manager, resumed) {
        value = null
        if (resumed) value = withContext(Dispatchers.IO) {
            // Both manager calls cross a system-service boundary and may time out.
            try {
                val supported = manager?.isAutofillSupported == true
                supported to (supported && manager?.hasEnabledAutofillServices() == true)
            } catch (_: RuntimeException) { false to false }
        }
    }
    val supported = status?.first == true
    val enabled = status?.second == true
    var launchFailed by remember(resumed) { mutableStateOf(false) }
    CapabilitySettingsRow(
        title = stringResource(when {
            !supported -> Res.string.autofill
            enabled -> Res.string.autofill_status_enabled
            else -> Res.string.autofill_status_disabled
        }),
        detail = stringResource(when {
            status == null -> Res.string.loading
            !supported -> Res.string.autofill_structured_fill_unavailable
            enabled -> Res.string.autofill_status_enabled_desc
            else -> Res.string.autofill_status_disabled_desc
        }),
        available = enabled,
        actionLabel = if (supported && !enabled) stringResource(Res.string.qs_open_autofill_settings) else null,
        onAction = {
            try {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                    Uri.fromParts("package", context.packageName, null)))
            } catch (_: ActivityNotFoundException) { launchFailed = true }
              catch (_: SecurityException) { launchFailed = true }
        },
    )
    if (launchFailed) Text(stringResource(Res.string.cannot_open_settings))
}
