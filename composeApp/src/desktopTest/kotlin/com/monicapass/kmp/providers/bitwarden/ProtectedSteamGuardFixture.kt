package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.steam.BitwardenSteamPayload
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

/** Synthetic account, real encrypted native field/attachment/password verification. */
internal class ProtectedSteamGuardFixture : AutoCloseable {
    val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { it.toByte() }, ByteArray(32) { (it+32).toByte() })
    private val fileKey = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { (it+3).toByte() }, ByteArray(32) { (it+35).toByte() })
    val password = "protected-synthetic-master"
    var now = 1_800_000L
    val account = run {
        val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, "synthetic@example.test", 2)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master); val bytes = key.encKey + key.macKey
        try { BitwardenVaultAccount("account", "https://vault.example.test", "https://vault.example.test/identity",
            "https://vault.example.test/api", "synthetic@example.test", "device", "access", accessTokenExpiresAtEpochMillis = Long.MAX_VALUE,
            vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(key), passwordVerification = BitwardenPasswordVerification(0,2,8,1,JvmBitwardenCrypto.encrypt(bytes,stretched))) }
        finally { master.fill(0); stretched.clear(); bytes.fill(0) }
    }
    var encrypted = JvmBitwardenCrypto.encryptFile(nativeSteamRaw.encodeToByteArray(), fileKey)
    var size = encrypted.size.toLong()
    var metadataMismatch = false
    var tamper = false
    var changeBefore = false
    var changeAfter = false
    var changed = false
    var gate: CompletableDeferred<Unit>? = null
    val started = CompletableDeferred<Unit>()
    private var extraEncrypted: ByteArray? = null
    private var extraMetadata: JsonObject? = null
    val requests = java.util.concurrent.CopyOnWriteArrayList<BitwardenHttpRequest>()
    private val metadata = buildJsonObject {
        put("id","file"); put("fileName",JvmBitwardenCrypto.encryptString("synthetic.maFile",key))
        put("key",JvmBitwardenCrypto.encrypt(fileKey.encKey+fileKey.macKey,key)); put("size",size.toString())
        put("url","https://storage.example.test/file?signature=synthetic")
    }
    var cipher = buildJsonObject {
        put("id","steam"); put("type",2); put("reprompt",1); put("favorite",false)
        put("name",JvmBitwardenCrypto.encryptString("Steam sample",key)); put("notes",JvmBitwardenCrypto.encryptString("original",key))
        put("revisionDate","revision"); put("secureNote",buildJsonObject { put("type",0) })
        put("fields",JsonArray(listOf(buildJsonObject {
            put("name",JvmBitwardenCrypto.encryptString("Monica.Type",key)); put("value",JvmBitwardenCrypto.encryptString("steam_mafile_v1",key)); put("type",0)
        })))
        put("attachments",JsonArray(listOf(metadata))); put("vendor",buildJsonObject { put("preserve","original") })
    }
    fun remote() = if (changed || changeBefore) JsonObject(cipher + ("vendor" to JsonPrimitive("changed-with-same-revision"))) else cipher
    fun root() = buildJsonObject {
        put("profile",buildJsonObject { put("id",account.accountId); put("email",account.email) })
        put("ciphers",JsonArray(listOf(cipher))); put("folders",JsonArray(emptyList()))
    }
    private fun response(doc: JsonObject) = BitwardenHttpResponse(200,body=doc.toString().encodeToByteArray())
    val service = JvmBitwardenVaultService(BitwardenHttpTransport { request ->
        requests += request; assertEquals("GET",request.method)
        when {
            request.url.endsWith("/attachment/extra") -> response(extraMetadata!!)
            request.url.contains("/attachment/") -> response(JsonObject((cipher["attachments"] as JsonArray).last().jsonObject + mapOf("size" to JsonPrimitive(size.toString()),
                "key" to if (metadataMismatch) JsonPrimitive("2.invalid") else metadata.getValue("key"))))
            request.url.startsWith("https://storage") -> {
                assertFalse("Authorization" in request.headers); assertEquals(BitwardenSteamPayload.MAX_BYTES+65,request.maxResponseBytes)
                started.complete(Unit); gate?.let { withContext(NonCancellable) { it.await() } }
                if (changeAfter) changed=true
                BitwardenHttpResponse(200,body=(if(request.url.contains("/extra?")) extraEncrypted!! else encrypted).copyOf().also { if (tamper) it[20]=(it[20].toInt() xor 1).toByte() })
            }
            request.url.contains("/sync") -> response(root())
            else -> response(remote())
        }
    }, nowEpochMillis = { now })
    suspend fun view() = service.restoreCached(account,BitwardenVaultSnapshot(account.accountId,account.vaultUrl,account.email,root().toString(),now))
    suspend fun read(password: String = this.password) = service.performProtectedCipherOperation(account,"steam","revision",password,BitwardenProtectedAction.SteamGuard)
    fun replacePlaintext(bytes: ByteArray) { encrypted.fill(0); encrypted=JvmBitwardenCrypto.encryptFile(bytes,fileKey); size=encrypted.size.toLong(); bytes.fill(0) }
    fun legacyWithUnrelatedAttachment() {
        extraEncrypted=JvmBitwardenCrypto.encryptFile("{\"unrelated\":true}".encodeToByteArray(),fileKey)
        extraMetadata=JsonObject(metadata+mapOf("id" to JsonPrimitive("extra"),"size" to JsonPrimitive(extraEncrypted!!.size.toString()),
            "fileName" to JsonPrimitive(JvmBitwardenCrypto.encryptString("notes.bin",key)),"url" to JsonPrimitive("https://storage.example.test/extra?signature=synthetic")))
        val main=JsonObject(metadata+("fileName" to JsonPrimitive(JvmBitwardenCrypto.encryptString("legacy-encrypted-name",key))))
        cipher=JsonObject(cipher+("attachments" to JsonArray(listOf(extraMetadata!!,main))))
    }
    override fun close() { gate?.complete(Unit); service.lock(); encrypted.fill(0);extraEncrypted?.fill(0); key.clear(); fileKey.clear() }
}

internal class ProtectedSteamAppFixture : AutoCloseable {
    val backend = ProtectedSteamGuardFixture()
    val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
    val vault = SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000),workerContext=Dispatchers.IO)
    private val adapter = object : BitwardenVaultService by backend.service {
        override suspend fun beginLogin(vaultUrl:String,email:String,password:String,captchaResponse:String?) = BitwardenVaultLoginResult.Ready(backend.view())
    }
    val app = VaultAppState(vault,scope,{backend.now},bitwardenVaultService=adapter)
    val state get() = app.providers
    init {
        runBlocking { vault.create("local-master"); state.hydrate() }
        app.desktopWorkspace.enabled=true; app.unlock("local-master")
        runBlocking { withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) } }
        state.show(); state.loginBitwarden(backend.account.vaultUrl,backend.account.email,"synthetic"); settle()
        state.selectBitwarden("steam")
    }
    fun settle() = runBlocking { withTimeout(20_000) { while (state.busy) delay(5) } }
    fun reveal() { state.revealProtectedBitwarden(backend.password); settle(); check(state.protectedDetail != null) }
    override fun close() { backend.gate?.complete(Unit); app.lock(); scope.cancel(); vault.close(); backend.close() }
}
