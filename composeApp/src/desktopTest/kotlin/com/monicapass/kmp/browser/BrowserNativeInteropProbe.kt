package com.monicapass.kmp.browser

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.platform.WindowsDpapiSecretStore
import com.monicapass.kmp.vault.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

/** Headless native browser fixture. Explicit selections/proof are test actions, not production authorization bypasses. */
object BrowserNativeInteropProbe {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        require(args.size == 1)
        val directory = File(args[0]).canonicalFile
        require(directory.isAbsolute && directory.name == "browser-native-fixture" && directory.isDirectory)
        val vault = SecureVaultService(JvmFileVaultStorage(File(directory, "synthetic.mkv")), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val password = "synthetic-browser-master"
        check(!vault.hasVault()); vault.create(password)
        vault.saveEntry(VaultEntry("synthetic-login", "Synthetic", "synthetic-browser-user", "synthetic-browser-secret", website = "http://localhost"), 1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = PortablePasskeyEngine(vault)
        val requests = ConcurrentHashMap<String, BrowserDocumentLease>()
        val operations = AtomicInteger()
        val fills = AtomicInteger()
        val received = AtomicInteger()
        val failures = java.util.concurrent.CopyOnWriteArrayList<String>()
        val stages = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun stage(value: String) { synchronized(stages) {
            stages += value
            File(directory, "native-stages.json").writeText(JsonArray(stages.map(::JsonPrimitive)).toString())
        } }
        fun context(value: JsonObject) = BrowserDocumentIdentity.fromAuthenticatedSender(value["tabId"]!!.jsonPrimitive.int,
            value["frameId"]!!.jsonPrimitive.int, value["documentId"]!!.jsonPrimitive.content,
            value["url"]!!.jsonPrimitive.content, value["origin"]!!.jsonPrimitive.content, true)
        val channel = BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, { peer, message ->
            val type = BrowserNativeProtocol.string(message, "type")
            if (type == "cancel") {
                val lease = requests.remove(message["id"]!!.jsonPrimitive.content)
                lease?.cancel(); stage("cancel_received:${lease != null}")
            }
            else if (type == "observe") requests[message["id"]!!.jsonPrimitive.content]?.observe(context(message["context"]!!.jsonObject))
            else if (type == "request") {
                received.incrementAndGet()
                val wire = message["request"]!!.jsonObject; val id = wire["id"]!!.jsonPrimitive.content
                val document = context(message["context"]!!.jsonObject)
                stage("received:${received.get()}:${wire["operation"]!!.jsonPrimitive.content}")
                val lease = BrowserDocumentLease(document, 120_000); check(requests.putIfAbsent(id, lease) == null)
                scope.launch {
                    try {
                        val output: JsonObject
                        if (wire["operation"]!!.jsonPrimitive.content == "fill_login") {
                            // Seed the exact synthetic origin once; later attempts must not mutate the account under proof.
                            if (fills.get() == 0) vault.saveEntry(vault.getAll().single().copy(website = document.origin), 1)
                            val result = CompletableDeferred<JsonObject>()
                            BrowserPasswordConfirmation(vault, scope, document, { peer.isCurrent() && lease.isCurrent() }, { result.complete(it) }, { result.completeExceptionally(IllegalStateException("confirmation_cancelled")) }, true).use { controller ->
                                controller.start(); withTimeout(10_000) { controller.view.first { it.phase == CredentialConfirmationPhase.CHOOSE } }
                                check(!result.isCompleted); controller.select("synthetic-login"); controller.verify(password)
                                output = withTimeout(10_000) { result.await() }
                            }
                            val count = fills.incrementAndGet()
                            stage("fill_prepared:$count")
                            if (count > 1) delay(1500)
                        } else {
                            val request = BrowserCredentialRequestDecoder.decode(wire.toString().encodeToByteArray(), document, true)
                            val caller = VerifiedPasskeyCaller("${peer.id}:$id", document.origin) { peer.isCurrent() && lease.isCurrent() }
                            val operation = if (request.kind == PasskeyOperationKind.CREATE) engine.beginRegistration(request.requestJson, caller, true)
                                else engine.beginAssertion(request.requestJson, caller, true)
                            if (wire["options"]!!.jsonObject["challenge"]!!.jsonPrimitive.content.startsWith("7g")) {
                                stage("assertion_waiting:${received.get()}")
                                withTimeout(10_000) { while (lease.isCurrent() && peer.isCurrent()) delay(20) }
                                check(!lease.isCurrent()) { "Native cancellation did not revoke the request" }
                            }
                            if (request.kind == PasskeyOperationKind.CREATE) engine.confirmCreation(operation.token)
                                else engine.confirmAccount(operation.token, operation.candidates.single().id)
                            var response: JsonObject? = null
                            engine.executeWithPassword(operation.token, password) { response = Json.parseToJsonElement(it.json).jsonObject }
                            output = checkNotNull(response)
                        }
                        peer.send(buildJsonObject { put("type", "result"); put("id", id); put("ok", true); put("result", output) }, { lease.isCurrent() && peer.isCurrent() })
                        operations.incrementAndGet()
                    } catch (failure: Exception) {
                        failures += "${wire["operation"]!!.jsonPrimitive.content}:${failure.javaClass.simpleName}"
                        stage("failed:${wire["operation"]!!.jsonPrimitive.content}:${failure.javaClass.simpleName}")
                        peer.send(buildJsonObject { put("type", "result"); put("id", id); put("ok", false); put("error", "cancelled") })
                    }
                }
            }
        }, { requests.values.forEach { it.cancel() }; requests.clear() }, WindowsDpapiSecretStore(File(directory, "secrets")))
        try {
            channel.start()
            File(directory, "ready.txt").writeText("ready")
            withTimeout(120_000) { while (!File(directory, "finish.txt").exists()) delay(200) }
            withTimeout(12_000) { while (failures.size < 3) delay(50) }
            check(operations.get() == 4 && fills.get() == 2 && received.get() == 7)
            check(failures.size == 3 && failures.all { it == "passkey_get:IllegalStateException" })
            check(vault.getPasskeys().size == 1)
            check(vault.getPasskeys().single().useCount == 1)
            vault.lock()
            val reopened = SecureVaultService(JvmFileVaultStorage(File(directory, "synthetic.mkv")), JvmVaultCrypto(defaultKdfIterations = 10_000))
            try {
                check(reopened.unlock(password) == VaultOpenResult.Success)
                check(reopened.getPasskeys().size == 1 && reopened.getPasskeys().single().useCount == 1)
            } finally { reopened.lock() }
            File(directory, "native-result.json").writeText("{\"passed\":true,\"operations\":${operations.get()},\"fills\":${fills.get()},\"received\":${received.get()},\"coldEncryptedRead\":true}")
        } finally {
            File(directory, "native-observations.json").writeText(buildJsonObject { put("operations", operations.get()); put("fills", fills.get()); put("received", received.get()); put("failures", JsonArray(failures.map(::JsonPrimitive))) }.toString())
            channel.close(); scope.cancel(); vault.lock()
        }
    }
}
