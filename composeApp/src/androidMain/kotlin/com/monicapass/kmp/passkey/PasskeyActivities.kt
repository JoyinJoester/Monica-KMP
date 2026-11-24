package com.monicapass.kmp.passkey

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.credentials.*
import androidx.credentials.exceptions.*
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.MonicaResourceProvider
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCreateActivity : PasskeyRequestActivity(PasskeyOperationKind.CREATE)

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyAuthActivity : PasskeyRequestActivity(PasskeyOperationKind.ASSERT)

/** One system request, one shared confirmation. No retained passkey or Keystore path. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
abstract class PasskeyRequestActivity internal constructor(private val kind: PasskeyOperationKind) : FragmentActivity() {
    private val resumed = AtomicBoolean(false)
    private val completed = AtomicBoolean(false)
    private val callerCurrent = AtomicBoolean(true)
    private var lease: AndroidCredentialRequestLease? = null
    private var controller: CredentialConfirmationController? = null
    private var receiver: BroadcastReceiver? = null
    private var prepareJob: Job? = null

    private class SystemRequest(val json: String, val hash: ByteArray?, val caller: CallingAppInfo)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState != null) { abort(); return }
        val uri = intent.data
        val id = uri?.lastPathSegment.orEmpty()
        if (intent.action != "com.monicapass.kmp.CREDENTIAL_$kind" || id.isBlank() ||
            uri.toString() != "monica-kmp-credential://request/$id") { abort(); return }
        val owned = AndroidCredentialRuntime.requests.find(id)
        if (owned == null || owned.kind != kind) { abort(); return }
        lease = owned
        prepareJob = lifecycleScope.launch {
            try {
                val actual = withContext(Dispatchers.IO) { systemRequest(owned) }
                val rp = withContext(Dispatchers.Default) {
                    if (kind == PasskeyOperationKind.CREATE) PasskeyWebAuthn.parseRegistration(actual.json).rpId
                    else PasskeyWebAuthn.parseAssertion(actual.json).rpId
                }
                val association = AndroidPasskeyOrigin.resolveAssociation(applicationContext, rp, actual.caller)
                val vault = AndroidVaultRuntime.get(this@PasskeyRequestActivity)
                check(resumed.get() && !completed.get() && vault.isUnlocked)
                check(owned.claim(association.caller, association.site, kind, actual.json, actual.hash, owned.selectedRecordId))
                observePackage(association.caller.packageName)
                check(withContext(Dispatchers.IO) { AndroidPasskeyOrigin.isStillInstalled(applicationContext, association.caller) })
                val preferences = vault.getUiPreferences()
                val caller = VerifiedPasskeyCaller.android(association, actual.hash) {
                    resumed.get() && !completed.get() && callerCurrent.get() && owned.isCurrent()
                }
                val confirmation = CredentialConfirmationController(PortablePasskeyEngine(vault), vault, lifecycleScope,
                    actual.json, kind, caller,
                    onResponse = { response ->
                        // The engine's durable commit and final checks have finished. A Main
                        // handoff still rechecks foreground/session/lease before system delivery.
                        lifecycleScope.launch(Dispatchers.IO) {
                            val installed = AndroidPasskeyOrigin.isStillInstalled(applicationContext, association.caller)
                            withContext(Dispatchers.Main.immediate) {
                                if (!installed || !caller.isCurrent() || kind == PasskeyOperationKind.ASSERT && response.recordId != owned.selectedRecordId) {
                                    abort(); return@withContext
                                }
                                val sent = owned.publish {
                                    if (completed.compareAndSet(false, true)) {
                                        val result = Intent()
                                        if (kind == PasskeyOperationKind.CREATE) PendingIntentHandler.setCreateCredentialResponse(result, CreatePublicKeyCredentialResponse(response.json))
                                        else PendingIntentHandler.setGetCredentialResponse(result, GetCredentialResponse(PublicKeyCredential(response.json)))
                                        setResult(Activity.RESULT_OK, result); finish()
                                    }
                                }
                                if (!sent) abort()
                            }
                        }
                    }, onAbort = { lifecycleScope.launch(Dispatchers.Main.immediate) { abort() } },
                    allowedCandidateIds = owned.selectedRecordId?.let { setOf(it) })
                controller = confirmation
                setContent {
                    MonicaResourceProvider(VaultLanguage.fromPreference(preferences.language)) {
                    val base = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(base.density * preferences.interfaceScalePercent.coerceIn(80, 120) / 100f, base.fontScale)) {
                    MonicaTheme(
                        themeMode = runCatching { VaultThemeMode.valueOf(preferences.themeMode) }.getOrDefault(VaultThemeMode.SYSTEM),
                        selectedColorScheme = runCatching { VaultColorScheme.valueOf(preferences.colorScheme) }.getOrDefault(VaultColorScheme.DEFAULT),
                        customColorSeeds = preferences.customColorSeeds.normalized(),
                        oledPureBlackEnabled = preferences.oledPureBlackEnabled,
                    ) {
                        BackHandler { abort() }
                        CredentialConfirmation(confirmation, onDismiss = ::abort)
                    }
                    }
                    }
                }
            } catch (cancelled: CancellationException) { abort(); throw cancelled }
            catch (_: Exception) { abort(failed = true) }
        }
    }

    private fun systemRequest(owned: AndroidCredentialRequestLease): SystemRequest {
        if (kind == PasskeyOperationKind.CREATE) {
            val provider = requireNotNull(PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent))
            val request = provider.callingRequest as? CreatePublicKeyCredentialRequest ?: error("Unsupported system request")
            return SystemRequest(request.requestJson, request.clientDataHash?.copyOf(), provider.callingAppInfo)
        }
        val provider = requireNotNull(PendingIntentHandler.retrieveProviderGetCredentialRequest(intent))
        require(provider.credentialOptions.size in 1..16) { "Too many system credential options" }
        val option = provider.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>()
            .filter { owned.matchesOption(it.requestJson, it.clientDataHash) }.singleOrNull()
            ?: error("System option differs from offered request")
        return SystemRequest(option.requestJson, option.clientDataHash?.copyOf(), provider.callingAppInfo)
    }

    private fun observePackage(packageName: String) {
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.data?.schemeSpecificPart == packageName) { callerCurrent.set(false); abort() }
            }
        }.also {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(this, it, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun onResume() { super.onResume(); resumed.set(true) }
    override fun onPause() {
        resumed.set(false)
        if (!completed.get()) abort()
        super.onPause()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); abort() }
    override fun onDestroy() {
        resumed.set(false); lease?.cancel(); controller?.close(); prepareJob?.cancel()
        lease?.let { AndroidCredentialRuntime.requests.remove(it.id) }
        receiver?.let { runCatching { unregisterReceiver(it) } }; receiver = null
        super.onDestroy()
    }

    private fun abort(failed: Boolean = false) {
        if (!completed.compareAndSet(false, true)) return
        lease?.cancel(); controller?.close()
        val result = Intent()
        if (kind == PasskeyOperationKind.CREATE) PendingIntentHandler.setCreateCredentialException(result,
            if (failed) CreateCredentialUnknownException("Unable to complete this verified request") else CreateCredentialCancellationException())
        else PendingIntentHandler.setGetCredentialException(result,
            if (failed) GetCredentialUnknownException("Unable to complete this verified request") else GetCredentialCancellationException())
        setResult(Activity.RESULT_OK, result); finish()
    }
}
