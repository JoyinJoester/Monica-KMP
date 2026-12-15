package com.monicapass.kmp.passkey.hardware

import com.monicapass.kmp.passkey.*
import com.sun.jna.*
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.PointerByReference
import org.json.JSONArray
import org.json.JSONObject

/** One native WebAuthn ceremony. Windows owns PIN/UV and touch; Monica never receives a private key. */
internal class WindowsPhysicalPasskey(
    private val requestJson: String,
    private val kind: PasskeyOperationKind,
    private val caller: VerifiedPasskeyCaller,
    private val window: HWND?,
    private val localDevelopment: Boolean = false,
    private val library: WebAuthnLibrary = api,
) : AutoCloseable {
    private val monitor = Any()
    private val cancellation = Memory(16)
    private var running = false
    private var closed = false
    private var released = false
    init {
        try { check(library.WebAuthNGetApiVersionNumber() >= 3); check(library.WebAuthNGetCancellationId(cancellation) == 0) }
        catch (failure: Throwable) { cancellation.close(); throw failure }
    }

    fun execute(): String {
        synchronized(monitor) { check(!closed && !running); running = true }
        try {
            check(caller.isCurrent())
            val registration = if (kind == PasskeyOperationKind.CREATE) PasskeyWebAuthn.parseRegistration(requestJson) else null
            val assertion = if (kind == PasskeyOperationKind.ASSERT) PasskeyWebAuthn.parseAssertion(requestJson) else null
            require(registration?.authenticatorAttachment != "platform")
            val rpId = registration?.rpId ?: checkNotNull(assertion).rpId
            caller.siteFor(rpId, localDevelopment)
            val raw = JSONObject(requestJson)
            val selection = raw.optJSONObject("authenticatorSelection")
            val uv = if (registration != null) selection?.optString("userVerification", "preferred") ?: "preferred"
                else raw.optString("userVerification", "preferred")
            val uvNumber = when (uv) { "required" -> 1; "preferred" -> 2; "discouraged" -> 3; else -> error("Invalid UV") }
            val clientBytes = caller.clientData(if (registration != null) "webauthn.create" else "webauthn.get",
                registration?.challengeText ?: checkNotNull(assertion).challengeText)
            val allocations = mutableListOf<Memory>()
            val nativeReferences = mutableListOf<Any>()
            fun buffer(bytes: ByteArray): Memory = Memory(bytes.size.toLong().coerceAtLeast(1)).also {
                it.clear(); if (bytes.isNotEmpty()) it.write(0, bytes, 0, bytes.size); allocations += it
            }
            try {
                val client = ClientData().apply { size = clientBytes.size; data = buffer(clientBytes) }
                val ids = registration?.excludedCredentialIds ?: checkNotNull(assertion).allowedCredentialIds
                // Retain both structs and their backing data for the entire blocking native call.
                val credentials = if (ids.isEmpty()) emptyArray() else NativeCredential().toArray(ids.size).map { it as NativeCredential }.toTypedArray()
                nativeReferences.addAll(credentials.toList())
                credentials.zip(ids).forEach { (credential, id) ->
                    val bytes = PasskeyWebAuthn.decodeBase64Url(id)
                    credential.id = buffer(bytes); credential.size = bytes.size; credential.write()
                }
                val list = CountPointer().apply { count = credentials.size; data = credentials.firstOrNull()?.pointer }
                val result = PointerByReference()
                val response = if (registration != null) {
                    require(-7 in registration.algorithms) { "This security key adapter requires ES256" }
                    val rp = RpInfo().apply { id = WString(rpId); name = WString(registration.rpName) }
                    val user = UserInfo().apply {
                        idSize = registration.userId.size; id = buffer(registration.userId)
                        name = WString(registration.userName); displayName = WString(registration.userDisplayName)
                    }
                    val algorithm = CoseParam().apply { write() }
                    nativeReferences.add(algorithm)
                    val params = CountPointer().apply { count = 1; data = algorithm.pointer }
                    val resident = selection?.optString("residentKey").orEmpty()
                    val options = MakeOptions().apply {
                        timeout = registration.timeoutMillis.toInt(); this.credentials = list; verification = uvNumber
                        residentRequired = if (resident == "required" || (resident.isEmpty() && selection?.optBoolean("requireResidentKey") == true)) 1 else 0
                        residentPreferred = if (resident == "preferred") 1 else 0
                        attestation = when (raw.optString("attestation", "none")) { "none" -> 1; "indirect" -> 2; "direct" -> 3; else -> error("Unsupported attestation") }
                        this.cancellation = this@WindowsPhysicalPasskey.cancellation
                    }
                    try {
                        check(library.WebAuthNAuthenticatorMakeCredential(window, rp, user, params, client, options, result) == 0) { "Security key ceremony failed" }
                        val native = NativeAttestation(checkNotNull(result.value)).apply { read() }
                        val id = binary(native.id, native.idSize, 4096)
                        val auth = binary(native.authData, native.authSize, 65535)
                        val data = proof(auth, rpId, uv == "required")
                        require(data.attestedCredentialData?.credentialId?.contentEquals(id) == true && data.attestedCredentialData.publicKeyAlgorithm == -7)
                        require(PasskeyWebAuthn.base64Url(id) !in ids)
                        val att = binary(native.attestationObject, native.objectSize, 262144)
                        val decoded = CborMap.decode(att) ?: error("Invalid attestation")
                        require(decoded.bytes("authData")?.contentEquals(auth) == true)
                        if (options.attestation == 1) require(decoded.string("fmt") == "none" && decoded["attStmt"] == emptyMap<Any, Any>())
                        credential(id).put("response", JSONObject().put("clientDataJSON", encode(clientBytes))
                            .put("attestationObject", encode(att)).put("authenticatorData", encode(auth)).put("publicKeyAlgorithm", -7)
                            .put("publicKey", encode(spki(checkNotNull(data.attestedCredentialData))))
                        ).put("clientExtensionResults", JSONObject().apply {
                            if (registration.credentialPropertiesRequested) {
                                // v4's resident-key result is only read when the native version supports it.
                                require(native.version >= 4)
                                val extended = NativeAttestationV4(result.value).apply { read() }
                                put("credProps", JSONObject().put("rk", extended.resident != 0))
                            }
                        })
                    } finally { result.value?.let(library::WebAuthNFreeCredentialAttestation) }
                } else {
                    val options = GetOptions().apply {
                        timeout = checkNotNull(assertion).timeoutMillis.toInt(); this.credentials = list; verification = uvNumber
                        this.cancellation = this@WindowsPhysicalPasskey.cancellation
                    }
                    try {
                        check(library.WebAuthNAuthenticatorGetAssertion(window, WString(rpId), client, options, result) == 0) { "Security key ceremony failed" }
                        val native = NativeAssertion(checkNotNull(result.value)).apply { read() }
                        val id = binary(native.credential.id, native.credential.size, 4096)
                        val auth = binary(native.authData, native.authSize, 65535)
                        require(!proof(auth, rpId, uv == "required").hasAttestedCredentialData)
                        require(ids.isEmpty() || encode(id) in ids)
                        val user = binary(native.user, native.userSize, 64, allowEmpty = true)
                        require(ids.isNotEmpty() || user.isNotEmpty())
                        credential(id).put("response", JSONObject().put("clientDataJSON", encode(clientBytes))
                            .put("authenticatorData", encode(auth)).put("signature", encode(binary(native.signature, native.signatureSize, 8192)))
                            .put("userHandle", if (user.isEmpty()) JSONObject.NULL else encode(user)))
                            .put("clientExtensionResults", JSONObject())
                    } finally { result.value?.let(library::WebAuthNFreeAssertion) }
                }
                synchronized(monitor) { check(!closed && caller.isCurrent()) }
                return response.toString()
            } finally { java.lang.ref.Reference.reachabilityFence(nativeReferences); allocations.forEach { it.clear(); it.close() }; clientBytes.fill(0) }
        } finally { synchronized(monitor) { running = false; closed = true; release() } }
    }
    override fun close() = synchronized(monitor) {
        if (!closed) {
            closed = true
            if (running) {
                library.WebAuthNCancelCurrentOperation(cancellation)
                // Covers cancellation racing the instant before the blocking native API starts.
                Thread({
                    while (true) {
                        Thread.sleep(50)
                        synchronized(monitor) {
                            if (!running) return@Thread
                            library.WebAuthNCancelCurrentOperation(cancellation)
                        }
                    }
                }, "Monica-WebAuthn-cancel").apply { isDaemon = true; start() }
            }
        }
        if (!running) release()
    }
    private fun release() { if (!released) { released = true; cancellation.close() } }

    companion object {
        private val api by lazy { Native.load("webauthn", WebAuthnLibrary::class.java) }
        val available get() = Platform.isWindows() && runCatching { api.WebAuthNGetApiVersionNumber() >= 3 }.getOrDefault(false)
        private fun encode(value: ByteArray) = PasskeyWebAuthn.base64Url(value)
        private fun credential(id: ByteArray) = JSONObject().put("id", encode(id)).put("rawId", encode(id))
            .put("type", "public-key").put("authenticatorAttachment", "cross-platform")
        internal fun proof(bytes: ByteArray, rpId: String, required: Boolean): AuthenticatorData {
            val data = AuthenticatorData.parse(bytes) ?: error("Invalid authenticator data")
            require(data.rpIdHash.contentEquals(PasskeyWebAuthn.sha256(rpId.toByteArray(Charsets.UTF_8))) && data.userPresent && (!required || data.userVerified))
            require(data.flags and 0x10 == 0 || data.flags and 0x08 != 0)
            return data
        }
        private fun binary(pointer: Pointer?, size: Int, max: Int, allowEmpty: Boolean = false): ByteArray {
            require(size in (if (allowEmpty) 0 else 1)..max)
            return if (size == 0) byteArrayOf() else checkNotNull(pointer).getByteArray(0, size)
        }
        private fun spki(key: AttestedCredentialData): ByteArray {
            require(key.keyType == 2 && key.curve == 1)
            val x = key.credentialPublicKey[-2L] as? ByteArray ?: error("Missing X")
            val y = key.credentialPublicKey[-3L] as? ByteArray ?: error("Missing Y")
            require(x.size == 32 && y.size == 32)
            return "3059301306072a8648ce3d020106082a8648ce3d03010703420004".hexToByteArray() + x + y
        }
    }
}

@Structure.FieldOrder("extensions", "transport", "enterprise", "largeBlob", "resident")
internal class NativeAttestationV4(pointer: Pointer? = null) : NativeAttestation(pointer) {
    @JvmField var extensions = CountPointer()
    @JvmField var transport = 0
    @JvmField var enterprise = 0
    @JvmField var largeBlob = 0
    @JvmField var resident = 0
}
