package com.monicapass.kmp.passkey

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.platform.AndroidVaultRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class MonicaCredentialProviderService : CredentialProviderService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>,
    ) {
        if (request !is BeginCreatePublicKeyCredentialRequest) {
            callback.onError(CreateCredentialUnknownException("Unsupported credential type"))
            return
        }
        val vault = AndroidVaultRuntime.get(this)
        if (!vault.isUnlocked) {
            callback.onError(CreateCredentialUnknownException("Unlock Monica before creating a passkey"))
            return
        }
        val parsed = runCatching { PasskeyWebAuthn.parseRegistration(request.requestJson) }
            .getOrElse {
                callback.onError(CreateCredentialUnknownException(it.message ?: "Invalid passkey request"))
                return
            }
        val pendingIntent = activityIntent(
            Intent(this, PasskeyCreateActivity::class.java).apply {
                putExtra(EXTRA_REQUEST_JSON, request.requestJson)
            },
        )
        val entry = CreateEntry.Builder(parsed.userName, pendingIntent)
            .setDescription("${parsed.rpName} (${parsed.rpId})")
            .build()
        callback.onResult(BeginCreateCredentialResponse.Builder().addCreateEntry(entry).build())
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>,
    ) {
        val vault = AndroidVaultRuntime.get(this)
        if (!vault.isUnlocked) {
            callback.onResult(BeginGetCredentialResponse.Builder().setCredentialEntries(emptyList()).build())
            return
        }
        scope.launch {
            try {
                val entries = mutableListOf<CredentialEntry>()
                for (option in request.beginGetCredentialOptions) {
                    if (option !is BeginGetPublicKeyCredentialOption) continue
                    val parsed = runCatching { PasskeyWebAuthn.parseAssertion(option.requestJson) }
                        .getOrNull() ?: continue
                    vault.getPasskeys()
                        .asSequence()
                        .filter { it.isUsableFor(parsed.rpId, parsed.allowedCredentialIds) }
                        .forEach { passkey -> entries += passkey.toCredentialEntry(option) }
                }
                callback.onResult(BeginGetCredentialResponse.Builder().setCredentialEntries(entries).build())
            } catch (failure: Throwable) {
                callback.onError(GetCredentialUnknownException(failure.message ?: "Passkey lookup failed"))
            }
        }
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>,
    ) {
        callback.onResult(null)
    }

    private fun VaultPasskey.isUsableFor(rpId: String, allowedIds: Set<String>): Boolean {
        if (this.rpId != rpId || privateKeyReference.isBlank()) return false
        if (!AndroidPasskeyKeyStore.contains(privateKeyReference)) return false
        val normalized = runCatching { PasskeyWebAuthn.normalizeCredentialId(credentialId) }.getOrNull()
            ?: return false
        return if (allowedIds.isNotEmpty()) normalized in allowedIds else isDiscoverable
    }

    private fun VaultPasskey.toCredentialEntry(
        option: BeginGetPublicKeyCredentialOption,
    ): PublicKeyCredentialEntry {
        val pendingIntent = activityIntent(
            Intent(this@MonicaCredentialProviderService, PasskeyAuthActivity::class.java).apply {
                putExtra(EXTRA_RECORD_ID, id)
                putExtra(EXTRA_CREDENTIAL_ID, credentialId)
                putExtra(EXTRA_REQUEST_JSON, option.requestJson)
            },
        )
        return PublicKeyCredentialEntry.Builder(
            this@MonicaCredentialProviderService,
            displayTitle(),
            pendingIntent,
            option,
        )
            .setDisplayName(rpName.ifBlank { rpId })
            .setIcon(Icon.createWithResource(this@MonicaCredentialProviderService, android.R.drawable.ic_lock_lock))
            .build()
    }

    private fun activityIntent(intent: Intent): PendingIntent = PendingIntent.getActivity(
        this,
        SystemClock.uptimeMillis().toInt(),
        intent,
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val EXTRA_REQUEST_JSON = "passkey_request_json"
        const val EXTRA_RECORD_ID = "passkey_record_id"
        const val EXTRA_CREDENTIAL_ID = "passkey_credential_id"
    }
}
