package com.monicapass.kmp.passkey

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.platform.AndroidVaultRuntime
import java.math.BigInteger
import java.security.interfaces.ECPublicKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyCreateActivity : FragmentActivity() {
    private var processing by mutableStateOf(false)
    private lateinit var request: PasskeyRegistrationRequest
    private lateinit var requestJson: String
    private var clientDataHash: ByteArray? = null
    private var callingAppInfo: CallingAppInfo? = null
    private var userVerified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val providerRequest = runCatching {
            PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent)
        }.getOrNull()
        val callingRequest = providerRequest?.callingRequest as? CreatePublicKeyCredentialRequest
        if (providerRequest == null || callingRequest == null) {
            fail("Missing trusted create request")
            return
        }
        callingAppInfo = providerRequest.callingAppInfo
        requestJson = callingRequest.requestJson
        clientDataHash = callingRequest.clientDataHash
        request = runCatching { PasskeyWebAuthn.parseRegistration(requestJson) }.getOrElse {
            fail(it.message ?: "Invalid create request")
            return
        }
        if (!AndroidVaultRuntime.get(this).isUnlocked) {
            fail("Unlock Monica before creating a passkey")
            return
        }
        setContent {
            PasskeyConfirmation(
                title = "创建通行密钥",
                relyingParty = request.rpName,
                account = request.userDisplayName,
                processing = processing,
                onConfirm = { verifyUserThen(::createPasskey) },
                onCancel = ::cancel,
            )
        }
    }

    private fun createPasskey() {
        if (processing) return
        processing = true
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { createResponse() } }
                .onSuccess { responseJson ->
                    val result = Intent()
                    PendingIntentHandler.setCreateCredentialResponse(
                        result,
                        CreatePublicKeyCredentialResponse(responseJson),
                    )
                    setResult(Activity.RESULT_OK, result)
                    finish()
                }
                .onFailure { fail(it.message ?: "Passkey creation failed") }
        }
    }

    private suspend fun createResponse(): String {
        val vault = AndroidVaultRuntime.get(this)
        check(vault.isUnlocked) { "Vault locked during passkey creation" }
        val existing = vault.getPasskeys().filter { it.rpId == request.rpId }
        require(existing.none { passkey ->
            runCatching { PasskeyWebAuthn.normalizeCredentialId(passkey.credentialId) }
                .getOrNull() in request.excludedCredentialIds
        }) { "A matching passkey already exists" }

        val credentialIdBytes = generateSequence { PasskeyWebAuthn.randomCredentialId() }
            .first { bytes ->
                val candidate = PasskeyWebAuthn.base64Url(bytes)
                existing.none { it.credentialId == candidate } &&
                    !AndroidPasskeyKeyStore.contains(AndroidPasskeyKeyStore.aliasFor(candidate))
            }
        val credentialId = PasskeyWebAuthn.base64Url(credentialIdBytes)
        val alias = AndroidPasskeyKeyStore.aliasFor(credentialId)
        val keyPair = AndroidPasskeyKeyStore.create(alias)
        val publicKey = keyPair.public as ECPublicKey
        val coseKey = PasskeyWebAuthn.createCoseEs256PublicKey(
            publicKey.w.affineX.toFixedUnsigned(32),
            publicKey.w.affineY.toFixedUnsigned(32),
        )
        val authenticatorData = PasskeyWebAuthn.createAttestedAuthenticatorData(
            request.rpId,
            credentialIdBytes,
            coseKey,
            userVerified = userVerified,
        )
        val attestationObject = PasskeyWebAuthn.createNoneAttestationObject(authenticatorData)
        val origin = AndroidPasskeyOrigin.resolve(this, requestJson, request.rpId, callingAppInfo)
        val clientDataJson = PasskeyWebAuthn.buildClientDataJson(
            "webauthn.create",
            request.challengeText,
            origin,
        )
        clientDataHash?.let { supplied ->
            // Registration with "none" attestation has no signature over this hash. Keeping
            // the system value here still forces malformed empty hashes to fail closed.
            require(supplied.size == 32) { "Invalid client data hash" }
        }
        val now = System.currentTimeMillis()
        val recordId = vault.createEntryId()
        try {
            vault.savePasskey(
                VaultPasskey(
                    id = recordId,
                    credentialId = credentialId,
                    rpId = request.rpId,
                    rpName = request.rpName,
                    userId = request.userIdText,
                    userName = request.userName,
                    userDisplayName = request.userDisplayName,
                    publicKeyAlgorithm = -7,
                    publicKey = PasskeyWebAuthn.base64Url(coseKey),
                    privateKeyReference = alias,
                    createdAtEpochMillis = now,
                    lastUsedAtEpochMillis = now,
                    isDiscoverable = request.discoverable,
                    isUserVerificationRequired = request.userVerificationRequired,
                    transports = listOf("internal"),
                    aaguid = "00000000-0000-0000-0000-000000000000",
                    isBackedUp = false,
                    passkeyMode = VaultPasskey.MODE_ANDROID_KEYSTORE,
                ),
                now,
            )
        } catch (failure: Throwable) {
            AndroidPasskeyKeyStore.delete(alias)
            throw failure
        }
        return buildJsonObject {
            put("id", credentialId)
            put("rawId", credentialId)
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PasskeyWebAuthn.base64Url(clientDataJson))
                put("attestationObject", PasskeyWebAuthn.base64Url(attestationObject))
                put("authenticatorData", PasskeyWebAuthn.base64Url(authenticatorData))
                put("publicKey", PasskeyWebAuthn.base64Url(publicKey.encoded))
                put("publicKeyAlgorithm", -7)
                put("transports", buildJsonArray { add(JsonPrimitive("internal")) })
            })
            put("clientExtensionResults", JsonObject(emptyMap()))
        }.toString()
    }

    private fun cancel() {
        val result = Intent()
        PendingIntentHandler.setCreateCredentialException(result, CreateCredentialCancellationException())
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun fail(message: String) {
        val result = Intent()
        PendingIntentHandler.setCreateCredentialException(result, CreateCredentialUnknownException(message))
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun verifyUserThen(action: () -> Unit) = verifyUser("确认创建通行密钥") { verified ->
        if (request.userVerificationRequired && !verified) {
            fail("This site requires biometric or device-credential verification")
            return@verifyUser
        }
        userVerified = verified
        action()
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class PasskeyAuthActivity : FragmentActivity() {
    private var processing by mutableStateOf(false)
    private lateinit var passkey: VaultPasskey
    private lateinit var request: PasskeyAssertionRequest
    private lateinit var requestJson: String
    private var clientDataHash: ByteArray? = null
    private var callingAppInfo: CallingAppInfo? = null
    private var userVerified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val providerRequest = runCatching {
            PendingIntentHandler.retrieveProviderGetCredentialRequest(intent)
        }.getOrNull()
        if (providerRequest == null) {
            fail("Missing trusted authentication request")
            return
        }
        callingAppInfo = providerRequest.callingAppInfo
        val recordId = intent.getStringExtra(MonicaCredentialProviderService.EXTRA_RECORD_ID).orEmpty()
        val expectedCredentialId = intent.getStringExtra(MonicaCredentialProviderService.EXTRA_CREDENTIAL_ID).orEmpty()
        val vault = AndroidVaultRuntime.get(this)
        if (!vault.isUnlocked) {
            fail("Unlock Monica before using a passkey")
            return
        }
        val option = providerRequest.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>()
            .firstOrNull { candidate ->
                runCatching {
                    val parsed = PasskeyWebAuthn.parseAssertion(candidate.requestJson)
                    parsed.allowedCredentialIds.isEmpty() ||
                        PasskeyWebAuthn.normalizeCredentialId(expectedCredentialId) in parsed.allowedCredentialIds
                }.getOrDefault(false)
            }
        if (option == null) {
            fail("No matching public-key request")
            return
        }
        requestJson = option.requestJson
        clientDataHash = option.clientDataHash
        request = runCatching { PasskeyWebAuthn.parseAssertion(requestJson) }.getOrElse {
            fail(it.message ?: "Invalid authentication request")
            return
        }
        passkey = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            vault.getPasskeys().firstOrNull { it.id == recordId }
        } ?: run {
            fail("Passkey is unavailable")
            return
        }
        val normalizedId = runCatching { PasskeyWebAuthn.normalizeCredentialId(passkey.credentialId) }.getOrNull()
        if (passkey.rpId != request.rpId || normalizedId == null ||
            (request.allowedCredentialIds.isNotEmpty() && normalizedId !in request.allowedCredentialIds) ||
            !AndroidPasskeyKeyStore.contains(passkey.privateKeyReference)
        ) {
            fail("Passkey does not match this request")
            return
        }
        setContent {
            PasskeyConfirmation(
                title = "使用通行密钥",
                relyingParty = passkey.rpName.ifBlank { passkey.rpId },
                account = passkey.displayTitle(),
                processing = processing,
                onConfirm = { verifyUserThen(::authenticate) },
                onCancel = ::cancel,
            )
        }
    }

    private fun authenticate() {
        if (processing) return
        processing = true
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { createResponse() } }
                .onSuccess { responseJson ->
                    val result = Intent()
                    PendingIntentHandler.setGetCredentialResponse(
                        result,
                        GetCredentialResponse(PublicKeyCredential(responseJson)),
                    )
                    setResult(Activity.RESULT_OK, result)
                    finish()
                }
                .onFailure { fail(it.message ?: "Passkey authentication failed") }
        }
    }

    private suspend fun createResponse(): String {
        val vault = AndroidVaultRuntime.get(this)
        check(vault.isUnlocked) { "Vault locked during passkey authentication" }
        val origin = AndroidPasskeyOrigin.resolve(this, requestJson, request.rpId, callingAppInfo)
        val clientDataJson = PasskeyWebAuthn.buildClientDataJson(
            "webauthn.get",
            request.challengeText,
            origin,
        )
        val hash = clientDataHash?.also { require(it.size == 32) { "Invalid client data hash" } }
            ?: PasskeyWebAuthn.sha256(clientDataJson)
        val authenticatorData = PasskeyWebAuthn.createAssertionAuthenticatorData(
            request.rpId,
            userVerified = userVerified,
        )
        val derSignature = AndroidPasskeyKeyStore.sign(
            passkey.privateKeyReference,
            authenticatorData + hash,
        )
        val now = System.currentTimeMillis()
        vault.savePasskey(
            passkey.copy(
                lastUsedAtEpochMillis = now,
                useCount = passkey.useCount + 1,
                signCount = 0,
            ),
            now,
        )
        return buildJsonObject {
            put("id", passkey.credentialId)
            put("rawId", passkey.credentialId)
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PasskeyWebAuthn.base64Url(clientDataJson))
                put("authenticatorData", PasskeyWebAuthn.base64Url(authenticatorData))
                put("signature", PasskeyWebAuthn.base64Url(derSignature))
                put("userHandle", passkey.userId)
            })
            put("clientExtensionResults", JsonObject(emptyMap()))
        }.toString()
    }

    private fun cancel() {
        val result = Intent()
        PendingIntentHandler.setGetCredentialException(result, GetCredentialCancellationException())
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun fail(message: String) {
        val result = Intent()
        PendingIntentHandler.setGetCredentialException(result, GetCredentialUnknownException(message))
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun verifyUserThen(action: () -> Unit) = verifyUser("确认使用通行密钥") { verified ->
        if (request.userVerificationRequired && !verified) {
            fail("This site requires biometric or device-credential verification")
            return@verifyUser
        }
        userVerified = verified
        action()
    }
}

private fun FragmentActivity.verifyUser(title: String, onVerified: (Boolean) -> Unit) {
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        onVerified(false)
        return
    }
    val prompt = BiometricPrompt(
        this,
        ContextCompat.getMainExecutor(this),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onVerified(true)
            }
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(authenticators)
            .build(),
    )
}

@Composable
private fun PasskeyConfirmation(
    title: String,
    relyingParty: String,
    account: String,
    processing: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(24.dp))
                Text(relyingParty, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text(account, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(32.dp))
                Button(
                    onClick = onConfirm,
                    enabled = !processing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (processing) CircularProgressIndicator() else Text("确认")
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !processing,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("取消") }
            }
        }
    }
}

private fun BigInteger.toFixedUnsigned(size: Int): ByteArray {
    val raw = toByteArray()
    val trimmed = if (raw.size > 1 && raw[0].toInt() == 0) raw.copyOfRange(1, raw.size) else raw
    require(trimmed.size <= size) { "EC coordinate is too large" }
    return ByteArray(size - trimmed.size) + trimmed
}
