package com.monicapass.kmp.browser

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.BrowserHandoff
import com.monicapass.kmp.platform.BrowserSelection
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.domain.PasswordUrlRules.Mode
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.vault.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.send.*
import kotlin.test.*

class BrowserPasswordConfirmationTest {
    private fun provider(host: String, uri: String = document.origin, match: Int? = null, reprompt: Int = 0): SavedBitwardenConnection {
        val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { it.toByte() }, ByteArray(32) { (it + 32).toByte() })
        try {
            val account = BitwardenVaultAccount("cloned-account", "https://$host", "https://$host/identity", "https://$host/api", "synthetic@$host", "device", "token", vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(key))
            val root = buildJsonObject {
                put("profile", buildJsonObject { put("id", account.accountId); put("email", account.email) })
                put("folders", JsonArray(emptyList()))
                put("ciphers", buildJsonArray { add(buildJsonObject {
                    put("id", "account"); put("type", 1); put("reprompt", reprompt); put("revisionDate", "revision")
                    put("name", JvmBitwardenCrypto.encryptString("Provider account", key))
                    put("login", buildJsonObject {
                        put("username", JvmBitwardenCrypto.encryptString("provider-$host", key))
                        put("password", JvmBitwardenCrypto.encryptString("secret-$host", key))
                        put("uris", buildJsonArray { add(buildJsonObject {
                            put("uri", JvmBitwardenCrypto.encryptString(uri, key)); if (match != null) put("match", match)
                        }) })
                    })
                }) })
            }
            return SavedBitwardenConnection(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, root.toString(), 1))
        } finally { key.clear() }
    }

    @Test fun localRulesNarrowTheCurrentOriginAndRespectTheFullPath() = runBlocking { fixture { vault, scope ->
        val source = vault.getAll().single()
        suspend fun add(id: String, mode: Mode, url: String) {
            val policy = PasswordUrlRules.encode(listOf(PasswordUrlRules.Rule(url, mode)))
            vault.saveEntry(source.copy(id = id, website = url, customFields = listOf(
                VaultCustomField("rule", PasswordUrlRules.FIELD, policy))), 2)
        }
        add("exact", Mode.EXACT, document.url)
        add("prefix", Mode.STARTS_WITH, document.origin + "/sign")
        add("different-query", Mode.EXACT, document.url + "?from=other")
        add("other-path", Mode.STARTS_WITH, document.origin + "/other")
        add("other-origin", Mode.BASE_DOMAIN, "https://example.com")
        add("never", Mode.NEVER, document.url)
        add("pattern", Mode.REGEX, ".*")
        BrowserPasswordConfirmation(vault, scope, document, { true }, { error("Unexpected delivery") }, {}).use { c ->
            c.start()
            assertEquals(setOf("account", "exact", "prefix"), await(c, CredentialConfirmationPhase.CHOOSE).candidates.map { it.id }.toSet())
        }
    } }

    @Test fun encryptedClonedProviderAccountsRequireSelectionProofAndRetainSourceIdentity() = runBlocking { fixture { vault, scope ->
        val sources = listOf(provider("first.test"), provider("second.test"))
        vault.saveProviderConnections(ProviderConnections(bitwarden = sources), vault.sessionGeneration, expected = vault.getProviderConnections())
        var result: JsonObject? = null
        BrowserPasswordConfirmation(vault, scope, document, { true }, { result = it }, {}).use { c ->
            c.start(); c.start()
            val candidates = await(c, CredentialConfirmationPhase.CHOOSE).candidates
            assertEquals(3, candidates.size); assertEquals(3, candidates.map { it.id }.toSet().size)
            assertFalse(candidates.toString().contains("secret-"))
            val chosen = candidates.single { it.sourceName?.contains("second.test") == true }
            c.select(chosen.id); c.verify("wrong")
            withTimeout(10_000) { c.view.first { it.passwordRejected } }; assertNull(result)
            c.verify(password); await(c, CredentialConfirmationPhase.SUCCESS)
            assertEquals("secret-second.test", result!!["password"]!!.jsonPrimitive.content)
            assertEquals("provider-second.test", result!!["username"]!!.jsonPrimitive.content)
            assertEquals(1, vault.getAll().size)
        }
    } }

    @Test fun sourceChangeAndLockRejectPendingProviderSelection() = runBlocking { fixture { vault, scope ->
        for (lock in listOf(false, true)) {
            val source = provider("first.test")
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(source)), vault.sessionGeneration, expected = vault.getProviderConnections())
            var delivered = false
            BrowserPasswordConfirmation(vault, scope, document, { true }, { delivered = true }, {}).use { c ->
                c.start(); val selected = await(c, CredentialConfirmationPhase.CHOOSE).candidates.single { it.sourceName != null }
                c.select(selected.id)
                if (lock) vault.lock() else vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(source.copy(snapshot = source.snapshot.copy(syncedAtEpochMillis = 2)))), vault.sessionGeneration, expected = vault.getProviderConnections())
                c.verify(password); await(c, if (lock) CredentialConfirmationPhase.LOCKED else CredentialConfirmationPhase.CANCELLED)
                assertFalse(delivered)
            }
        }
    } }

    @Test fun protectedFrozenNeverMatchAndForeignOriginProviderCredentialsAreExcluded() = runBlocking { fixture { vault, scope ->
        val sources = listOf(provider("protected.test", reprompt = 1), provider("never.test", match = 5),
            provider("regex.test", match = 4), provider("path.test", document.origin + "/different", match = 2),
            provider("exact.test", document.origin + "/different", match = 3), provider("other.test", "https://evil.login.example.com"),
            provider("port.test", "https://login.example.com:444"), provider("http.test", "http://login.example.com"),
            provider("frozen.test").let { it.copy(account = it.account.copy(requiresReconciliation = true)) },
            provider("reauth.test").let { it.copy(account = it.account.copy(requiresReauthentication = true)) })
        vault.saveProviderConnections(ProviderConnections(bitwarden = sources), vault.sessionGeneration, expected = vault.getProviderConnections())
        BrowserPasswordConfirmation(vault, scope, document, { true }, { error("Must not deliver") }, {}).use { c ->
            c.start(); assertEquals(listOf("account"), await(c, CredentialConfirmationPhase.CHOOSE).candidates.map { it.id })
        }
    } }

    @Test fun nativeSelectionRechecksSourceOriginAndAuthorizationAfterProof() = runBlocking { fixture { vault, scope ->
        var url = document.origin; var valid = true; var reads = 0; var delivered: JsonObject? = null
        val native = NativeLoginSource(ProviderSearchKind.KEEPASS, "synthetic-source", "Native", { valid }, {
            listOf(LoginSummary("account", "Native login", "native", listOf(document.origin)),
                LoginSummary("wrong", "Wrong port", "ignored", listOf(document.origin + ":8443")))
        }, { id -> check(id == "account"); reads++; LoginValue("native", "native-secret", listOf(url)) })
        suspend fun attempt(change: () -> Unit, phase: CredentialConfirmationPhase) {
            BrowserPasswordConfirmation(vault, scope, document, { true }, { delivered = it }, {}, nativeSources = { listOf(native) }).use { c ->
                c.start(); val found = await(c, CredentialConfirmationPhase.CHOOSE).candidates
                assertEquals(2, found.size)
                c.select(found.single { it.sourceName != null }.id)
                val before = reads
                c.verify("wrong"); withTimeout(10_000) { c.view.first { it.passwordRejected } }
                assertEquals(before, reads)
                change(); c.verify(password); await(c, phase)
            }
        }
        attempt({ url = "https://other.invalid" }, CredentialConfirmationPhase.CANCELLED); assertNull(delivered)
        url = document.origin
        attempt({ valid = false }, CredentialConfirmationPhase.CANCELLED); assertNull(delivered)
        valid = true; attempt({}, CredentialConfirmationPhase.SUCCESS)
        assertEquals("native-secret", delivered?.get("password")?.jsonPrimitive?.content)
    } }

    @Test fun switchingWorkspaceDuringCacheInspectionOrVerificationRevokesAllChoices() = runBlocking { fixture { vault, scope ->
        val saved = provider("first.test")
        vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, vault.getProviderConnections())
        val workspace = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway)
        workspace.hydrate()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val backend = object : BitwardenVaultService by UnavailableBitwardenVaultService {
            override suspend fun inspectCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView {
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return BitwardenVaultView(account, snapshot, emptyList(), emptyList())
            }
        }
        try {
            BrowserPasswordConfirmation(vault, scope, document, workspace.browserLoginValidity(), { fail() }, {}, bitwarden = backend).use { c ->
                c.start()
                withTimeout(5000) { entered.await() }
                workspace.home()
                release.complete(Unit)
                assertTrue(await(c, CredentialConfirmationPhase.CANCELLED).candidates.isEmpty())
            }
            BrowserPasswordConfirmation(vault, scope, document, workspace.browserLoginValidity(), { fail() }, {}).use { c ->
                c.start()
                val row = await(c, CredentialConfirmationPhase.CHOOSE).candidates.single { it.sourceName != null }
                c.select(row.id)
                workspace.home()
                c.refresh()
                c.verify(password)
                assertNull(await(c, CredentialConfirmationPhase.CANCELLED).account)
            }
        } finally { release.complete(Unit); workspace.lock() }
    } }

    @Test fun cacheFromAnotherAccountOrRevisionCannotSupplyCandidates() = runBlocking { fixture { vault, scope ->
        val saved = provider("first.test")
        val other = provider("second.test")
        vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, vault.getProviderConnections())
        val service = JvmBitwardenVaultService()
        val view = service.inspectCached(saved.account, saved.snapshot)
        for (changed in listOf(view.copy(account = other.account), view.copy(snapshot = other.snapshot),
            view.copy(account = saved.account.copy(vaultKeyBase64 = "other-key")))) {
            val backend = object : BitwardenVaultService by service {
                override suspend fun inspectCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = changed
            }
            BrowserPasswordConfirmation(vault, scope, document, { true }, { fail() }, {}, bitwarden = backend).use { c ->
                c.start()
                assertEquals(listOf("account"), await(c, CredentialConfirmationPhase.CHOOSE).candidates.map { it.id })
            }
        }
    } }

    @Test fun decodingAcceptsOnlyExplicitFieldSetsAndTypedOptions() {
        fun options(vararg fields: String) = buildJsonObject {
            put("fields", JsonArray(fields.map(::JsonPrimitive)))
            fields.forEach { put(it + "Id", "synthetic-field-" + it) }
        }
        for (mode in BrowserLoginAction.Fill.entries) {
            val action = BrowserLoginAction.decode("fill_login", options(*mode.fields.toTypedArray()))
            assertEquals(mode, assertIs<BrowserLoginAction.Read>(action).mode)
        }
        assertFails { BrowserLoginAction.decode("fill_login", options("otp", "password")) }
        assertFails { BrowserLoginAction.decode("fill_login", options("username", "username")) }
        assertFails { BrowserLoginAction.decode("save_login", buildJsonObject { put("password", 1234) }) }
        assertFails { BrowserLoginAction.decode("save_login", buildJsonObject { put("password", "x"); put("origin", document.origin) }) }
        val save = BrowserLoginAction.decode("save_login", buildJsonObject { put("password", "proposed-secret") })
        assertFalse(save.toString().contains("proposed-secret"))
    }

    @Test fun stepsReturnOnlyTheSelectedFieldAndOtpNeverExportsTheSeed() = runBlocking { fixture { vault, scope ->
        val row = vault.getAll().single()
        val seed = "JBSWY3DPEHPK3PXP"
        vault.saveEntry(row.copy(authenticatorKey = seed), 2)
        for (mode in listOf(BrowserLoginAction.Fill.USERNAME, BrowserLoginAction.Fill.PASSWORD, BrowserLoginAction.Fill.OTP)) {
            var result: JsonObject? = null
            BrowserPasswordConfirmation(vault, scope, document, { true }, { result = it }, {},
                action = BrowserLoginAction.Read(mode)).use { c ->
                c.start()
                c.select(await(c, CredentialConfirmationPhase.CHOOSE).candidates.single().id)
                val before = System.currentTimeMillis() / 1000
                c.verify(password)
                await(c, CredentialConfirmationPhase.SUCCESS)
                val payload = checkNotNull(result)
                assertEquals(mode.fields, payload.keys.toList())
                val value = payload.values.single().jsonPrimitive.content
                when (mode) {
                    BrowserLoginAction.Fill.USERNAME -> assertEquals(row.username, value)
                    BrowserLoginAction.Fill.PASSWORD -> assertEquals(row.password, value)
                    else -> {
                        assertTrue(value.matches(Regex("[0-9]{6}")))
                        assertTrue((before..System.currentTimeMillis() / 1000).any { generateVaultOtp(VaultAuthenticatorData(seed), it) == value })
                    }
                }
            }
        }
    } }

    @Test fun boundOtpRequiresOneLiveLocalTotp() {
        val entry = VaultEntry("login", "demo", "user", "p")
        val data = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", boundPasswordId = entry.id)
        val item = VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP", authenticator = data)
        assertEquals(data, browserTotp(entry, listOf(item)))
        assertNull(browserTotp(entry, listOf(item, item.copy(id = "other"))))
        assertNull(browserTotp(entry.copy(authenticatorKey = data.secret), listOf(item)))
        for (invalid in listOf(item.copy(isArchived = true), item.copy(isDeleted = true), item.copy(keepassDatabaseId = 1),
            item.copy(authenticator = data.copy(boundPasswordId = "other")), item.copy(authenticator = data.copy(otpType = VaultOtpType.HOTP)))) {
            assertNull(browserTotp(entry, listOf(invalid)))
        }
    }

    @Test fun saveAndChangeRequireApprovalPreserveAccountAndReturnOnlyReceipt() = runBlocking { fixture { vault, scope ->
        var notifications = 0
        suspend fun approve(name: String?, value: String, creating: Boolean) {
            var receipt: JsonObject? = null
            BrowserPasswordConfirmation(vault, scope, document, { true }, { receipt = it }, {},
                action = BrowserLoginAction.Save(name, value), onSaved = { notifications++ }).use { c ->
                c.start()
                val view = await(c, CredentialConfirmationPhase.CHOOSE)
                assertEquals(creating, c.creating)
                assertFalse(view.toString().contains(value))
                c.select(view.candidates.single { it.account == "new-user" }.id)
                c.verify("incorrect")
                withTimeout(10_000) { c.view.first { it.passwordRejected } }
                assertNull(receipt)
                assertTrue(vault.getAll().none { it.password == value })
                c.verify(password)
                await(c, CredentialConfirmationPhase.SUCCESS)
                assertEquals(buildJsonObject { put("saved", true) }, receipt)
            }
        }
        approve("new-user", "first-secret", true)
        val row = vault.getAll().single { it.username == "new-user" }
        assertEquals(document.origin, row.website)
        vault.saveEntry(row.copy(notes = "keep"), System.currentTimeMillis())
        approve("new-user", "second-secret", false)
        approve(null, "third-secret", false)
        assertEquals(3, notifications)
        vault.lock()
        assertIs<VaultOpenResult.Success>(vault.unlock(password))
        val updated = vault.getAll().single { it.id == row.id }
        assertEquals("keep", updated.notes)
        assertEquals("third-secret", updated.password)
        assertEquals(listOf("second-secret", "first-secret"), updated.passwordHistory.map { it.password })
        assertEquals(2, vault.getAll().size)
    } }

    @Test fun staleSaveCannotOverwriteOrCreateDuplicates() = runBlocking { fixture { vault, scope ->
        for (name in listOf("new-user", "synthetic-user")) {
            val current = AtomicBoolean(true)
            BrowserPasswordConfirmation(vault, scope, document, current::get, { error("Unexpected delivery") }, {},
                action = BrowserLoginAction.Save(name, "stale-secret")).use { c ->
                c.start()
                c.select(await(c, CredentialConfirmationPhase.CHOOSE).candidates.single().id)
                if (c.creating) vault.saveEntry(VaultEntry("new", "New", name, "other", website = document.origin), 2)
                else current.set(false)
                c.verify(password)
                await(c, CredentialConfirmationPhase.CANCELLED)
                assertTrue(vault.getAll().none { it.password == "stale-secret" })
                assertEquals(1, vault.getAll().count { it.username == name })
            }
        }
    } }


    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { bytes = data.copyOf() }
    }
    private val password = "synthetic-master"
    private val document = BrowserDocumentIdentity.fromAuthenticatedSender(1,0,"synthetic-document","https://login.example.com/signin","https://login.example.com")
    private suspend fun fixture(test: suspend (SecureVaultService, CoroutineScope) -> Unit) {
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000)); vault.create(password)
        vault.saveEntry(VaultEntry("account", "Synthetic account", "synthetic-user", "synthetic-secret", website = document.origin), 1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { test(vault, scope) } finally { scope.cancel(); vault.lock() }
    }
    private suspend fun await(c: BrowserPasswordConfirmation, phase: CredentialConfirmationPhase) = withTimeout(10_000) { c.view.first { it.phase == phase } }
    @Test fun approvedBrowserHintOnlyReordersExistingChoicesOnceAndStillRequiresProof() = runBlocking { fixture { vault, scope ->
        vault.saveEntry(VaultEntry("other", "Other", "other-user", "other-secret", website = document.origin), 1)
        var now = 0L
        val handoff = BrowserHandoff { now }
        val hint = BrowserSelection(document.origin, "local", "other") {}
        val client = java.util.UUID.randomUUID()
        handoff.offer(hint, client) { true }
        handoff.revoke(client, null)
        assertNull(handoff.take(document.origin))
        handoff.offer(BrowserSelection(document.origin, "local", "other") { handoff.revoke(client, null) }, client) { true }
        assertNull(handoff.take(document.origin))
        handoff.offer(hint) { true }
        assertNull(handoff.take(document.origin + ":444"))
        assertNull(handoff.take(document.origin))
        handoff.offer(hint) { true }
        now += 60_000_000_000L
        assertNull(handoff.take(document.origin))
        handoff.offer(hint) { false }
        assertNull(handoff.take(document.origin))
        handoff.offer(hint) { true }
        BrowserPasswordConfirmation(vault, scope, document, { true }, { fail() }, {}, handoff = handoff).use { controller ->
            controller.start()
            val choices = await(controller, CredentialConfirmationPhase.CHOOSE)
            assertEquals(listOf("other", "account"), choices.candidates.map { it.id })
            assertNull(choices.account)
            assertNull(handoff.take(document.origin))
            controller.select("other")
            assertEquals(CredentialConfirmationPhase.VERIFY, controller.view.value.phase)
        }
    } }

    @Test fun passwordRequiresChosenAccountAndProofAndDeliversOnlyOneAccount() = runBlocking { fixture { vault, scope ->
        vault.saveEntry(VaultEntry("other", "Other", "other-user", "other-secret", website = document.origin), 1)
        var result: JsonObject? = null; var deliveries = 0
        BrowserPasswordConfirmation(vault, scope, document, { true }, { result = it; deliveries++ }, {}).use { c ->
            c.start(); val view = await(c, CredentialConfirmationPhase.CHOOSE)
            assertEquals(2, view.candidates.size); assertFalse(view.toString().contains("synthetic-secret"))
            c.verify(password); assertNull(result)
            c.select("account"); c.verify("wrong"); withTimeout(10_000) { c.view.first { it.passwordRejected } }; assertNull(result)
            c.verify(password); await(c, CredentialConfirmationPhase.SUCCESS)
            assertEquals("synthetic-user", result!!["username"]!!.jsonPrimitive.content)
            assertEquals("synthetic-secret", result!!["password"]!!.jsonPrimitive.content)
            assertEquals(setOf("username", "password"), result!!.keys); assertEquals(1, deliveries)
            c.verify(password); assertEquals(1, deliveries)
        }
    } }
    @Test fun editedAccountOrNavigationCannotUseOldSelection() = runBlocking { fixture { vault, scope ->
        for (navigate in listOf(false, true)) {
            val current = AtomicBoolean(true); var delivered = false
            BrowserPasswordConfirmation(vault, scope, document, current::get, { delivered = true }, {}).use { c ->
                c.start(); await(c, CredentialConfirmationPhase.CHOOSE); c.select("account")
                if (navigate) current.set(false) else vault.saveEntry(vault.getAll().single().copy(password = "changed-secret"), 2)
                c.verify(password); await(c, CredentialConfirmationPhase.CANCELLED); assertFalse(delivered)
            }
        }
    } }
    @Test fun exactHttpsOriginAndLocalOwnershipAreRequiredAndLockClearsSummaries() = runBlocking { fixture { vault, scope ->
        for ((id, url) in listOf("subdomain" to "https://evil.login.example.com", "port" to "https://login.example.com:444", "http" to "http://login.example.com"))
            vault.saveEntry(VaultEntry(id, id, "other-user", "other-secret", website = url), 1)
        vault.saveEntry(VaultEntry("provider", "Provider", "other-user", "other-secret", website = document.origin, keepassDatabaseId = 1), 1)
        BrowserPasswordConfirmation(vault, scope, document, { true }, { error("Must not deliver") }, {}).use { c ->
            c.start(); assertEquals(listOf("account"), await(c, CredentialConfirmationPhase.CHOOSE).candidates.map { it.id })
            vault.lock(); c.refresh(); val view = await(c, CredentialConfirmationPhase.LOCKED)
            assertTrue(view.candidates.isEmpty()); assertNull(view.account)
        }
    } }
}
