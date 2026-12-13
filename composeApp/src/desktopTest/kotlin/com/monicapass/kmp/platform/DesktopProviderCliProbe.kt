package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.vault.*
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Run against the packaged app JARs and its actual CLI. Never accepts an existing profile directory. */
fun main(args: Array<String>) = runBlocking {
    val binary = File(args[0]).canonicalFile.also { check(it.isFile) }
    val dir = File(args[1]).canonicalFile.also { check(it.mkdir()) }
    val scope = CoroutineScope(SupervisorJob() + DesktopCliUiDispatcher)
    val service = SecureVaultService(JvmFileVaultStorage(File(dir,"vault.mkv")),JvmVaultCrypto(),workerContext = Dispatchers.IO)
    val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { it.toByte() },ByteArray(32) { (it+32).toByte() })
    fun enc(value: String) = JvmBitwardenCrypto.encryptString(value,key)
    val account = BitwardenVaultAccount("synthetic-id","https://vault.example.test","https://vault.example.test/identity",
        "https://vault.example.test/api","alice@example.test","device-fixture","fixture-token","fixture-refresh",Long.MAX_VALUE,JvmBitwardenCrypto.encodeKey(key))
    val rev = "2026-11-01T00:00:00Z"
    val original = buildJsonObject {
        put("id","cipher-1"); put("type",1); put("name",enc("Remote Login")); put("revisionDate",rev)
        put("favorite",false); put("reprompt",0); put("notes",enc("fixture-private-note")); put("opaqueFixture",31)
        putJsonObject("login") { put("password",enc("fixture-private-value")); put("username",enc("fixture-private-user")); put("uris",JsonArray(emptyList())) }
    }
    val remote = java.util.concurrent.atomic.AtomicReference(original)
    val restricted = JsonObject(original + mapOf("reprompt" to JsonPrimitive(1),"id" to JsonPrimitive("protected"),"name" to JsonPrimitive(enc("Restricted Login"))))
    fun sync() = buildJsonObject { putJsonObject("profile") { put("id",account.accountId); put("email",account.email) }
        put("folders",JsonArray(emptyList())); put("ciphers",JsonArray(listOf(remote.get(),restricted))) }
    val puts = AtomicInteger()
    val http = HttpServer.create(InetSocketAddress("127.0.0.1",0),4)
    http.createContext("/") { exchange -> exchange.use { x ->
        val result = when {
            x.requestMethod == "PUT" && x.requestURI.path == "/api/ciphers/cipher-1" -> {
                val raw = x.requestBody.readBytes().decodeToString()
                check("fixture-private" !in raw && "Renamed Remote" !in raw)
                val patch = Json.parseToJsonElement(raw).jsonObject
                check(patch["lastKnownRevisionDate"] == JsonPrimitive(rev))
                JsonObject((patch - "lastKnownRevisionDate") + mapOf("id" to JsonPrimitive("cipher-1"),
                    "revisionDate" to JsonPrimitive("2026-11-02T00:00:00Z"))).also { remote.set(it); puts.incrementAndGet() }
            }
            x.requestMethod == "GET" && x.requestURI.path == "/api/sync" -> sync()
            x.requestMethod == "GET" && x.requestURI.path == "/api/ciphers/cipher-1" -> remote.get()
            else -> error("Unexpected synthetic endpoint")
        }.toString().encodeToByteArray()
        x.sendResponseHeaders(200,result.size.toLong()); x.responseBody.write(result)
    } }; http.start()
    val bw = JvmBitwardenVaultService(BitwardenHttpTransport { req -> withContext(Dispatchers.IO) {
        val uri = URI(req.url); check(uri.host == "vault.example.test" && uri.scheme == "https")
        val c = URI("http","127.0.0.1:"+http.address.port,uri.path,uri.query,null).toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try { c.requestMethod = req.method; c.readTimeout = 5000; c.connectTimeout = 3000; c.instanceFollowRedirects = false
            req.body?.let { c.doOutput = true; c.outputStream.use { out -> out.write(it) } }
            BitwardenHttpResponse(c.responseCode,body=c.inputStream.use { it.readBytes() })
        } finally { c.disconnect() }
    } })
    val kfile = File(dir,"fixture.kdbx")
    val gateway = object : LocalKeePassGateway {
        override val available = true
        override suspend fun choose(create: Boolean) = LocalKeePassSelection(kfile.name,kfile.path,source(kfile.path))
        override fun source(location: String) = JvmLocalKeePassSource(location)
    }
    val app = VaultAppState(service,scope,System::currentTimeMillis,localKeePassGateway=gateway,bitwardenVaultService=bw)
    val raised = AtomicInteger()
    val bridge = DesktopLoginBridge(File(dir,"grants"),{app},{ raised.incrementAndGet(); Unit })
    suspend fun <T> ui(block: suspend () -> T): T = withContext(DesktopCliUiDispatcher) { block() }
    suspend fun settled(predicate: () -> Boolean) = withTimeout(20000) { while (!ui { predicate() }) delay(10) }
    suspend fun grant(kind: String, manage: Boolean = true) = ui {
        bridge.enable(bridge.choices().single { it.kind == kind },manage); bridge.grant!!.file
    }
    fun cli(file: File, vararg args: String, ok: Boolean = true): JsonObject {
        val p = ProcessBuilder(listOf(binary.path,"--json","desktop","--client",file.path)+args).start()
        p.outputStream.close(); check(p.waitFor(40,TimeUnit.SECONDS))
        val raw = p.inputStream.readBytes().decodeToString()
        check("fixture-private" !in raw && raw.isNotBlank())
        val v = Json.parseToJsonElement(raw).jsonObject
        check((p.exitValue()==0)==ok && v["ok"] == JsonPrimitive(ok)) { args.first() + " / " + v["error"] }
        return if (ok) v.getValue("data").jsonObject else v
    }
    fun row(file: File,title: String): String {
        val rows = cli(file,"search",title)["items"]!!.jsonArray
        return rows.single().jsonObject.let { check(it.keys == setOf("title","handle") && it["title"]==JsonPrimitive(title)); it["handle"]!!.jsonPrimitive.content }
    }
    try {
        service.create("synthetic-local-master")
        service.upsert(VaultEntry("local-id","Local Login","fixture-private-user","fixture-private-value"))
        service.upsert(VaultEntry("agent-id","Team/Review Login","fixture-private-agent","fixture-private-value"))
        val empty = service.getProviderConnections()
        service.saveProviderConnections(empty.copy(bitwarden=listOf(SavedBitwardenConnection(account,
            BitwardenVaultSnapshot(account.accountId,account.vaultUrl,account.email,sync().toString(),1000)))),service.sessionGeneration,empty)
        service.lock(); ui { app.desktopSessionInvalidation=bridge::close; app.unlock("synthetic-local-master") }; settled { app.isUnlocked && !app.isBusy }
        val loc = grant("local")
        check(cli(loc,"sources")["source"]!!.jsonObject["kind"] == JsonPrimitive("local"))
        cli(loc,"open",row(loc,"Local Login")); check(ui { app.requestedPasswordDetailId } == "local-id")
        check(raised.get() == 1)
        ui { app.consumePasswordDetailRequest(); check(app.requestedPasswordDetailId == null) }
        val staleRow = row(loc,"Local Login")
        cli(loc,"rename",row(loc,"Local Login"),"Renamed Local")
        cli(loc,"rename",staleRow,"Not written",ok=false)
        check(service.getAll().single { it.id == "local-id" }.let { it.title=="Renamed Local" && it.password=="fixture-private-value" })
        println("Local: real CLI search, open, durable rename, stale selection denied")
        val ro = ui {
            bridge.enable(bridge.choices().single { it.kind == "local" }, false, titlePrefix = "Team/")
            bridge.grant!!.file
        }
        cli(ro,"rename","unknown","No",ok=false)
        verifyDesktopMcp(binary,ro)
        check(ui { app.requestedPasswordDetailId == "agent-id" && app.selectedEntryId == "agent-id" })
        check(raised.get() == 2)
        ui { app.providers.chooseKeePass(true,"Synthetic","synthetic-kdbx-master") }; settled { !app.providers.busy }
        cli(ro,"search",ok=false)
        val group = ui { app.providers.keepassWorkspace!!.rootGroupId }
        suspend fun addK(title: String, hidden: Boolean = false) {
            ui { app.providers.saveKeePass(null,group,NativeKeePassEntryPatch(listOf(NativeKeePassField("Title",title,hidden),
                NativeKeePassField("Password","fixture-private-value",true)))) }; settled { !app.providers.busy }
        }
        addK("Native Login"); addK("Restricted Login",true)
        val kp = grant("kdbx"); check(cli(kp,"search")["items"]!!.jsonArray.size==1)
        cli(kp,"open",row(kp,"Native Login")); check(ui { app.providers.keepassDetail?.entry?.rawTitle } == "Native Login")
        check(raised.get() == 3)
        val kid=ui { app.providers.keepassDetail!!.entry.id }
        cli(kp,"rename",row(kp,"Native Login"),"Renamed Native")
        val reopened=JvmNativeKeePassSession(JvmLocalKeePassSource(kfile.path))
        try { reopened.open(KdbxCredentials("synthetic-kdbx-master")); val detail = reopened.entry(kid)
            check(detail.entry.rawTitle=="Renamed Native" && detail.fields.single { it.name=="Password" }.value=="fixture-private-value")
        } finally { reopened.lock() }
        println("KDBX: protected title excluded; rename verified after independent encrypted-file reopen")
        ui { app.providers.openBitwarden(app.providers.connections.bitwarden.single()) }; settled { !app.providers.busy }
        cli(kp,"search",ok=false)
        val bit = grant("bitwarden"); check(cli(bit,"search")["items"]!!.jsonArray.size==1)
        cli(bit,"open",row(bit,"Remote Login")); check(ui { app.providers.bitwardenDetail?.id } == "cipher-1")
        cli(bit,"rename",row(bit,"Remote Login"),"Renamed Remote")
        check(puts.get()==1 && remote.get()["opaqueFixture"]==JsonPrimitive(31))
        check(JvmBitwardenCrypto.decryptToString(remote.get()["name"]!!.jsonPrimitive.content,key)=="Renamed Remote")
        check(JvmBitwardenCrypto.decryptToString(remote.get()["login"]!!.jsonObject["password"]!!.jsonPrimitive.content,key)=="fixture-private-value")
        check(service.getAll().single { it.id == "local-id" }.title=="Renamed Local" && raised.get()==4)
        val again=grant("bitwarden"); ui { bridge.close() }; cli(again,"sources",ok=false)
        val last=grant("local"); ui { app.lock() }; cli(last,"search",ok=false)
        println("Bitwarden: protected cipher excluded, one revision-guarded HTTP PUT, encrypted fields preserved; revoke/switch/lock denied")
    } finally {
        ui { bridge.close(); app.providers.lock(); scope.cancel() }; service.close(); key.clear(); http.stop(0)
    }
}

internal fun verifyDesktopMcp(binary: File, grant: File) {
    val p = ProcessBuilder(binary.path,"desktop","--client",grant.path,"mcp").start()
    try {
        val writer=p.outputStream.bufferedWriter(); val reader=p.inputStream.bufferedReader()
        fun send(msg: String) { writer.write(msg); writer.newLine(); writer.flush() }
        fun result(): JsonObject {
            val line = checkNotNull(reader.readLine())
            check("fixture-private" !in line && "agent-id" !in line)
            return Json.parseToJsonElement(line).jsonObject.getValue("result").jsonObject
        }
        send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""")
        check(result()["serverInfo"]!!.jsonObject["name"]==JsonPrimitive("monica-desktop-catalog"))
        send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        send("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""")
        val tools=result()["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        check(tools==setOf("monica_search_login_titles","monica_open_login"))
        send("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"monica_search_login_titles","arguments":{"query":"Login"}}}""")
        val data=result().getValue("structuredContent").jsonObject
        val item=data["items"]!!.jsonArray.single().jsonObject
        check(item.keys==setOf("title","handle") && item["title"]==JsonPrimitive("Team/Review Login"))
        send("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"monica_open_login","arguments":{"handle":"${item["handle"]!!.jsonPrimitive.content}"}}}""")
        check(result().getValue("structuredContent")==buildJsonObject { put("status", "opened") })
        send("""{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"monica_open_login","arguments":{"handle":"${item["handle"]!!.jsonPrimitive.content}"}}}""")
        check(result()["isError"]==JsonPrimitive(true))
        send("""{"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"rename","arguments":{"title":"Not written"}}}""")
        check(result()["isError"]==JsonPrimitive(true))
        writer.close(); check(p.waitFor(5,TimeUnit.SECONDS))
        println("MCP: stdio negotiation, title-only search, one-use Monica open, replay denied")
    } finally { p.destroyForcibly() }
}
