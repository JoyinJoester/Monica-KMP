package com.monicapass.kmp.passkey.hardware

import com.monicapass.kmp.passkey.*
import com.sun.jna.*
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.PointerByReference
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.*
import org.junit.Test

class WindowsPhysicalCeremonyTest {
    private val create = """{"rp":{"id":"example.com","name":"Example"},"user":{"id":"AQID","name":"fixture","displayName":"Test"},"challenge":"AQIDBAUGBwgJCgsMDQ4PEA","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"required","userVerification":"required"},"extensions":{"credProps":true}}"""
    private val get = """{"rpId":"example.com","challenge":"AQIDBAUGBwgJCgsMDQ4PEA","userVerification":"required","allowCredentials":[]}"""
    private fun caller(origin: String = "https://example.com", current: () -> Boolean = { true }) = VerifiedPasskeyCaller("synthetic-document", origin, current)
    private class Api : WebAuthnLibrary {
        var calls = 0
        var freed = 0
        var touch = true
        var uv = true
        var rp = "example.com"
        var wait = false
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val cancelled = AtomicBoolean()
        val allocations = mutableListOf<Memory>()
        val outputs = mutableListOf<Structure>()
        val id = byteArrayOf(4, 5, 6)
        var capturedClient = ""
        private fun memory(bytes: ByteArray) = Memory(bytes.size.toLong()).also { it.write(0, bytes, 0, bytes.size); allocations += it }
        override fun WebAuthNGetApiVersionNumber() = 3
        override fun WebAuthNGetCancellationId(id: Pointer) = 0
        override fun WebAuthNCancelCurrentOperation(id: Pointer): Int { cancelled.set(true); proceed.countDown(); return 0 }
        private fun before(client: ClientData) {
            calls++; capturedClient = String(client.data!!.getByteArray(0, client.size), Charsets.UTF_8)
            entered.countDown()
            if (wait) check(proceed.await(5, TimeUnit.SECONDS))
        }
        override fun WebAuthNAuthenticatorMakeCredential(window: HWND?, rp: RpInfo, user: UserInfo, params: CountPointer,
            client: ClientData, options: MakeOptions, result: PointerByReference): Int {
            before(client)
            assertEquals(2, options.attachment); assertEquals(1, options.verification); assertEquals(1, options.residentRequired)
            assertEquals("example.com", rp.id.toString()); assertEquals(1, params.count)
            val public = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public as ECPublicKey
            fun coordinate(n: java.math.BigInteger) = n.toByteArray().let { if (it.size >= 32) it.takeLast(32).toByteArray() else ByteArray(32 - it.size) + it }
            val cose = PasskeyWebAuthn.createCoseEs256PublicKey(coordinate(public.w.affineX), coordinate(public.w.affineY))
            val auth = PasskeyWebAuthn.createAttestedAuthenticatorData(this.rp, id, cose, userVerified = uv)
            if (!touch) auth[32] = (auth[32].toInt() and 0xfe).toByte()
            val att = PasskeyWebAuthn.createNoneAttestationObject(auth)
            val output = NativeAttestationV4().apply {
                version = 4; authSize = auth.size; authData = memory(auth)
                objectSize = att.size; attestationObject = memory(att); idSize = this@Api.id.size; this.id = memory(this@Api.id)
                resident = 1; write()
            }
            outputs += output; result.value = output.pointer
            return 0
        }
        override fun WebAuthNAuthenticatorGetAssertion(window: HWND?, rp: WString, client: ClientData, options: GetOptions, result: PointerByReference): Int {
            before(client); assertEquals(2, options.attachment)
            val auth = PasskeyWebAuthn.createAssertionAuthenticatorData(this.rp, userVerified = uv)
            if (!touch) auth[32] = (auth[32].toInt() and 0xfe).toByte()
            val output = NativeAssertion().apply {
                version = 1; authSize = auth.size; authData = memory(auth)
                signatureSize = 3; signature = memory(byteArrayOf(1, 2, 3))
                credential = NativeCredential().apply { size = this@Api.id.size; id = memory(this@Api.id) }
                userSize = 3; user = memory(byteArrayOf(1, 2, 3)); write()
            }
            outputs += output; result.value = output.pointer; return 0
        }
        private fun free() { freed++; allocations.forEach { it.close() }; allocations.clear(); outputs.clear() }
        override fun WebAuthNFreeCredentialAttestation(result: Pointer) = free()
        override fun WebAuthNFreeAssertion(result: Pointer) = free()
    }
    @Test fun nativeRegistrationAndAssertionReturnExactSiteChallengeAndHardwareAttachment() {
        for ((raw, kind) in listOf(create to PasskeyOperationKind.CREATE, get to PasskeyOperationKind.ASSERT)) {
            val api = Api()
            WindowsPhysicalPasskey(raw, kind, caller(), null, library = api).use {
                val result = JSONObject(it.execute())
                assertEquals("cross-platform", result.getString("authenticatorAttachment"))
                assertEquals("BAUG", result.getString("id"))
                val client = JSONObject(api.capturedClient)
                assertEquals("https://example.com", client.getString("origin")); assertEquals("AQIDBAUGBwgJCgsMDQ4PEA", client.getString("challenge"))
                if (kind == PasskeyOperationKind.CREATE) assertTrue(result.getJSONObject("clientExtensionResults").getJSONObject("credProps").getBoolean("rk"))
                else assertEquals("AQID", result.getJSONObject("response").getString("userHandle"))
                assertEquals(1, api.calls); assertEquals(1, api.freed)
            }
        }
    }
    @Test fun invalidOriginAndPlatformOnlyRequestNeverEnterNativeCeremony() {
        val api = Api()
        WindowsPhysicalPasskey(create, PasskeyOperationKind.CREATE, caller("https://evil.example"), null, library = api).use { assertFails { it.execute() } }
        val platform = JSONObject(create).apply { getJSONObject("authenticatorSelection").put("authenticatorAttachment", "platform") }.toString()
        WindowsPhysicalPasskey(platform, PasskeyOperationKind.CREATE, caller(), null, library = api).use { assertFails { it.execute() } }
        assertEquals(0, api.calls)
    }
    @Test fun invalidProofIsRejectedAndNativeMemoryIsAlwaysFreed() {
        for (bad in listOf("rp", "touch", "uv")) {
            val api = Api().apply { when (bad) { "rp" -> rp = "evil.example"; "touch" -> touch = false; else -> uv = false } }
            WindowsPhysicalPasskey(get, PasskeyOperationKind.ASSERT, caller(), null, library = api).use { assertFails { it.execute() } }
            assertEquals(1, api.freed)
        }
    }
    @Test fun cancellationRevokesLateNativeSuccessWithoutSoftwareFallback() {
        val api = Api().apply { wait = true }
        val executor = Executors.newSingleThreadExecutor()
        val ceremony = WindowsPhysicalPasskey(get, PasskeyOperationKind.ASSERT, caller(), null, library = api)
        try {
            val result = executor.submit<String> { ceremony.execute() }
            assertTrue(api.entered.await(5, TimeUnit.SECONDS))
            ceremony.close()
            assertFails { result.get(5, TimeUnit.SECONDS) }
            assertTrue(api.cancelled.get()); assertEquals(1, api.calls); assertEquals(1, api.freed)
        } finally { ceremony.close(); executor.shutdownNow() }
    }
}
