package com.monicapass.kmp.passkey

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Bundle
import android.os.OutcomeReceiver
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.provider.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.vault.*
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

/** Actual Android API/certificate/component checks; no claim of a system RP roundtrip. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class AndroidProviderBoundaryDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val password = "synthetic-device-only-password"
    private val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
    private val create = """{"rp":{"id":"example.com","name":"Synthetic"},"user":{"id":"AQID","name":"user","displayName":"User"},"challenge":"$challenge","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"required"}}"""
    private val get = """{"rpId":"example.com","challenge":"$challenge"}"""
    private fun info(origin: String? = null): CallingAppInfo {
        val signing = requireNotNull(context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
        return CallingAppInfo(context.packageName, signing, origin)
    }
    private fun identity(): AndroidCallerIdentity {
        val caller = info(); val certificates = caller.signingInfo.apkContentsSigners.map { it.toByteArray() }
        return AndroidCallerIdentity.checked(caller.packageName, certificates, certificates)
    }
    private fun links(caller: AndroidCallerIdentity) =
        """[{"relation":["delegate_permission/common.get_login_creds"],"target":{"namespace":"android_app","package_name":"${caller.packageName}","sha256_cert_fingerprints":["${caller.certificateSha256}"]}}]""".toByteArray()
    private fun pins(caller: AndroidCallerIdentity) =
        """{"apps":[{"type":"android","info":{"package_name":"${caller.packageName}","signatures":[{"build":"release","cert_fingerprint_sha256":"${caller.certificateSha256}"}]}}]}"""
    private fun lease(kind: PasskeyOperationKind = PasskeyOperationKind.CREATE) = AndroidCredentialRequestLease(identity(),
        PasskeySite("https://example.com", "example.com"), kind, if (kind == PasskeyOperationKind.CREATE) create else get,
        null, 1L, 120_000L, currentGeneration = { 1L })

    @After fun cleanupRequests() { AndroidCredentialRuntime.requests.cancelAll() }

    @Test fun realInstalledCertificateBuildsIndependentAndroidClientOrigin() {
        val caller = identity()
        val digest = MessageDigest.getInstance("SHA-256").digest(info().signingInfo.apkContentsSigners.single().toByteArray())
        assertEquals("android:apk-key-hash:" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest), caller.nativeOrigin)
        assertTrue(AndroidPasskeyOrigin.isStillInstalled(context, caller))
    }

    @Test fun differentReportedCertificateCannotImpersonateInstalledApplication() {
        val actual = info().signingInfo.apkContentsSigners.map { it.toByteArray() }
        assertFails { AndroidCallerIdentity.checked(context.packageName, listOf(byteArrayOf(1)), actual) }
        val forged = AndroidCallerIdentity.checked(context.packageName, listOf(byteArrayOf(1)), listOf(byteArrayOf(1)))
        assertFalse(AndroidPasskeyOrigin.isStillInstalled(context, forged))
    }

    @Test fun androidXRejectsDelegatedOriginWithoutProductionReleasePin() {
        val caller = info("https://example.com")
        assertTrue(caller.isOriginPopulated())
        val production = context.assets.open("passkey_privileged_apps.json").bufferedReader().use { it.readText() }
        assertFails { caller.getOrigin(production) }
        // Local fixture allowlist exercises AndroidX itself, not production browser authorization.
        assertEquals("https://example.com", caller.getOrigin(pins(identity())))
    }

    @Test fun nativeFixtureDalRequiresExactActualPackageAndCurrentCertificate() {
        val caller = identity()
        val association = AndroidPasskeyAssociation.nativeApp(caller, "example.com", links(caller))
        assertEquals(caller.nativeOrigin, association.site.origin)
        assertFails { AndroidPasskeyAssociation.nativeApp(caller, "example.com", links(caller).decodeToString().replace(caller.packageName, "com.other.app").toByteArray()) }
        assertFails { VerifiedPasskeyCaller("forged", caller.nativeOrigin) { true }.siteFor("example.com") }
    }

    @Test fun preCancelledAndroidSignalDoesNotInvokeCreateCallbackOrReadVault() {
        val service = MonicaCredentialProviderService(); val count = AtomicInteger()
        try {
            service.onBeginCreateCredentialRequest(BeginCreatePublicKeyCredentialRequest(create, info(), Bundle()),
                CancellationSignal().apply { cancel() }, object : OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException> {
                    override fun onResult(result: BeginCreateCredentialResponse) { count.incrementAndGet() }
                    override fun onError(error: CreateCredentialException) { count.incrementAndGet() }
                })
            assertEquals(0, count.get())
        } finally { service.onDestroy() }
    }

    @Test fun preCancelledClearPreservesUnrelatedPendingRequestAndHasNoCallback() {
        val lease = lease(); AndroidCredentialRuntime.requests.offer("fixture", lease)
        val service = MonicaCredentialProviderService(); val count = AtomicInteger()
        try {
            service.onClearCredentialStateRequest(ProviderClearCredentialStateRequest(info()), CancellationSignal().apply { cancel() },
                object : OutcomeReceiver<Void?, ClearCredentialException> {
                    override fun onResult(result: Void?) { count.incrementAndGet() }
                    override fun onError(error: ClearCredentialException) { count.incrementAndGet() }
                })
            assertEquals(0, count.get()); assertTrue(lease.isCurrent())
        } finally { service.onDestroy() }
    }

    @Test fun realClearSignalRevokesProcessRequestAndReturnsExactlyOnce() {
        val lease = lease(); AndroidCredentialRuntime.requests.offer("fixture", lease)
        val signal = CancellationSignal(); val service = MonicaCredentialProviderService(); val count = AtomicInteger()
        try {
            service.onClearCredentialStateRequest(ProviderClearCredentialStateRequest(info()), signal,
                object : OutcomeReceiver<Void?, ClearCredentialException> {
                    override fun onResult(result: Void?) { count.incrementAndGet() }
                    override fun onError(error: ClearCredentialException) { throw AssertionError("Unexpected clear failure", error) }
                })
            signal.cancel()
            assertEquals(1, count.get()); assertFalse(lease.isCurrent()); assertNull(AndroidCredentialRuntime.requests.find(lease.id))
        } finally { service.onDestroy() }
    }

    @Test fun createActivityRejectsUnownedIntentWithSystemExceptionResult() {
        ActivityScenario.launchActivityForResult<PasskeyCreateActivity>(Intent(context, PasskeyCreateActivity::class.java)).use {
            val result = it.result
            assertEquals(Activity.RESULT_OK, result.resultCode)
            val exception = result.resultData.getParcelableExtra("android.service.credentials.extra.CREATE_CREDENTIAL_EXCEPTION", android.credentials.CreateCredentialException::class.java)
            assertEquals(CreateCredentialCancellationException().type, assertNotNull(exception).type)
        }
    }

    @Test fun oneShotIdentityWithoutRealSystemRequestCannotCreateCredential() {
        val lease = lease(); AndroidCredentialRuntime.requests.offer("fixture", lease)
        val intent = Intent(context, PasskeyCreateActivity::class.java).apply {
            action = "com.monicapass.kmp.CREDENTIAL_CREATE"; data = Uri.parse("monica-kmp-credential://request/${lease.id}")
        }
        ActivityScenario.launchActivityForResult<PasskeyCreateActivity>(intent).use {
            assertEquals(Activity.RESULT_OK, it.result.resultCode)
            assertTrue(it.result.resultData.hasExtra("android.service.credentials.extra.CREATE_CREDENTIAL_EXCEPTION"))
        }
        assertFalse(lease.isCurrent())
    }

    @Test fun authActivityRejectsProcessRestartTokenAndDifferentOperation() {
        val lease = lease(); AndroidCredentialRuntime.requests.offer("fixture", lease)
        val intent = Intent(context, PasskeyAuthActivity::class.java).apply {
            action = "com.monicapass.kmp.CREDENTIAL_ASSERT"; data = Uri.parse("monica-kmp-credential://request/${lease.id}")
        }
        ActivityScenario.launchActivityForResult<PasskeyAuthActivity>(intent).use {
            assertEquals(Activity.RESULT_OK, it.result.resultCode)
            assertTrue(it.result.resultData.hasExtra("android.service.credentials.extra.GET_CREDENTIAL_EXCEPTION"))
        }
        assertTrue(lease.isCurrent()) // An unrelated malformed intent does not seize this request.
        AndroidCredentialRuntime.requests.cancelAll()
        ActivityScenario.launchActivityForResult<PasskeyAuthActivity>(intent).use {
            assertTrue(it.result.resultData.hasExtra("android.service.credentials.extra.GET_CREDENTIAL_EXCEPTION"))
        }
    }

    private suspend fun register(engine: PortablePasskeyEngine, caller: VerifiedPasskeyCaller): String {
        val operation = engine.beginRegistration(create, caller); engine.confirmCreation(operation.token)
        var response: PasskeyOperationResponse? = null
        engine.executeWithPassword(operation.token, password) { response = it }
        return assertNotNull(response).recordId
    }
    private suspend fun assertion(engine: PortablePasskeyEngine, caller: VerifiedPasskeyCaller): JsonObject {
        val operation = engine.beginAssertion(get, caller); engine.confirmAccount(operation.token, operation.candidates.single().id)
        var response: PasskeyOperationResponse? = null
        engine.executeWithPassword(operation.token, password) { response = it }
        return Json.parseToJsonElement(assertNotNull(response).json).jsonObject["response"]!!.jsonObject
    }
    private fun decode(value: JsonElement) = Base64.getUrlDecoder().decode(value.jsonPrimitive.content)
    private fun verify(publicKey: String, response: JsonObject, hash: ByteArray) {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(publicKey)))
        assertTrue(Signature.getInstance("SHA256withECDSA").run {
            initVerify(key); update(decode(response["authenticatorData"]!!) + hash); verify(decode(response["signature"]!!))
        })
    }

    @Test fun actualAndroidSoftwareKeyColdDiskSignatureMatchesIndependentPlatformProvider() = runBlocking(Dispatchers.Default) {
        val file = File(context.filesDir, "provider-fixture-${UUID.randomUUID()}.mkv")
        try {
            val vault = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
            val caller = VerifiedPasskeyCaller.android(AndroidPasskeyAssociation.nativeApp(identity(), "example.com", links(identity())), null) { true }
            val id = register(PortablePasskeyEngine(vault), caller); vault.lock()
            val fresh = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000))
            assertIs<VaultOpenResult.Success>(fresh.unlock(password))
            val response = assertion(PortablePasskeyEngine(fresh), caller); val data = decode(response["clientDataJSON"]!!)
            assertEquals(identity().nativeOrigin, Json.parseToJsonElement(data.decodeToString()).jsonObject["origin"]!!.jsonPrimitive.content)
            val record = fresh.getPasskeys().single(); assertEquals(id, record.id)
            verify(record.publicKey, response, MessageDigest.getInstance("SHA-256").digest(data))
            fresh.lock()
        } finally { assertTrue(!file.exists() || file.delete()) }
    }

    @Test fun actualAndroidDelegatedHashSignsOriginalBrowserDataWithPlaceholderJson() = runBlocking(Dispatchers.Default) {
        val file = File(context.filesDir, "provider-fixture-${UUID.randomUUID()}.mkv")
        try {
            val vault = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
            val identity = identity(); val origin = assertNotNull(info("https://example.com").getOrigin(pins(identity)))
            val association = AndroidPasskeyAssociation.browser(identity, origin, "example.com", pins(identity))
            val actualData = """{"type":"webauthn.get","origin":"https://example.com","challenge":"$challenge","crossOrigin":false}""".toByteArray()
            val hash = MessageDigest.getInstance("SHA-256").digest(actualData)
            val createHash = MessageDigest.getInstance("SHA-256").digest(actualData.decodeToString().replace("webauthn.get", "webauthn.create").toByteArray())
            val engine = PortablePasskeyEngine(vault); register(engine, VerifiedPasskeyCaller.android(association, createHash) { true })
            val response = assertion(engine, VerifiedPasskeyCaller.android(association, hash) { true })
            assertEquals("{}", decode(response["clientDataJSON"]!!).decodeToString())
            verify(vault.getPasskeys().single().publicKey, response, hash)
            vault.lock()
        } finally { assertTrue(!file.exists() || file.delete()) }
    }
}
