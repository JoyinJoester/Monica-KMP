package com.monicapass.kmp.platform.globalfill

import kotlinx.coroutines.runBlocking
import com.monicapass.kmp.providers.keepass.*
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class WindowsAccessibilityFillTest {
    @Test fun capturedTargetUsesOpaqueProcessControlIdentityAndSecretsOnlyInTheHandshake() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend, ownPid = 99).use { engine ->
            val target = assertNotNull(engine.capture())
            val text = "Synthetic-only-password!".toCharArray()
            assertTrue(engine.fillFocused(target, text, { true }).succeeded)
            assertEquals("Synthetic-only-password!", backend.seenSecrets?.get("text")?.jsonPrimitive?.content)
            assertFalse(backend.requests.last().toString().contains("Synthetic-only-password!"))
            assertEquals("123456789", backend.requests.last()["target"]?.jsonObject?.get("startedTicks")?.jsonPrimitive?.content)
            assertContentEquals("Synthetic-only-password!".toCharArray(), text)
            assertTrue(backend.secretBufferWasCleared)
        }
    }

    @Test fun lockedSessionNeverInvokesASecretProviderOrFillBackend() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            assertEquals(WindowsFillStatus.SESSION_REVOKED, engine.fillFocused(target, "Synthetic".toCharArray(), { false }).status)
            assertEquals(1, backend.requests.size)
            assertNull(backend.seenSecrets)
        }
    }

    @Test fun revokedSessionBetweenTargetValidationAndHandshakeNeverSendsCredentials() = runBlocking {
        var unlocked = true
        val backend = FakeBackend().apply { beforeSecrets = { unlocked = false } }
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            assertEquals(WindowsFillStatus.SESSION_REVOKED, engine.fillFocused(target, "Synthetic".toCharArray(), { unlocked }).status)
            assertNull(backend.seenSecrets)
        }
    }

    @Test fun replacingACaptureRejectsTheOlderTargetWithoutSendingSecrets() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val older = assertNotNull(engine.capture())
            val newer = assertNotNull(engine.capture())
            assertNotSame(older, newer)
            assertEquals(WindowsFillStatus.STALE_TARGET, engine.fillFocused(older, "Synthetic".toCharArray(), { true }).status)
            assertEquals(2, backend.requests.size)
        }
    }

    @Test fun disallowedPassiveCaptureDoesNotTouchTheExistingTarget() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            assertNull(engine.capture { false })
            assertEquals(1, backend.requests.size)
            assertTrue(engine.fillFocused(target, charArrayOf('x'), { true }).succeeded)
        }
    }

    @Test fun passiveCaptureRevokedWhileItsHelperReturnsCannotReplaceTheActiveTarget() = runBlocking {
        var passiveAllowed = true
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            backend.beforeCapture = { passiveAllowed = false }
            assertNull(engine.capture { passiveAllowed })
            assertTrue(engine.fillFocused(target, charArrayOf('x'), { true }).succeeded)
        }
    }

    @Test fun expiredOrCancelledTargetCannotWriteToAWindow() = runBlocking {
        var clock = 1L
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend, { clock }).use { engine ->
            val target = assertNotNull(engine.capture())
            clock += 60_000_000_001L
            assertEquals(WindowsFillStatus.STALE_TARGET, engine.fillFocused(target, charArrayOf('x'), { true }).status)
            val fresh = assertNotNull(engine.capture())
            engine.cancel()
            assertEquals(WindowsFillStatus.STALE_TARGET, engine.fillFocused(fresh, charArrayOf('x'), { true }).status)
            assertTrue(backend.cancelled)
            assertNull(backend.seenSecrets)
        }
    }

    @Test fun keyboardFallbackRequiresExplicitConsentAndRejectsControlKeys() = runBlocking {
        val backend = FakeBackend(canValue = false, canKeyboard = true).apply {
            fillResponse = buildJsonObject { put("status", "filled"); put("fieldsWritten", 1); put("usedKeyboard", true); put("charactersWritten", 2) }
        }
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            assertEquals(WindowsFillStatus.UNSUPPORTED, engine.fillFocused(target, "示例".toCharArray(), { true }).status)
            assertEquals(WindowsFillStatus.UNSUPPORTED, engine.fillFocused(target, "line\nnext".toCharArray(), { true }, true).status)
            assertEquals(1, backend.requests.size)
            val result = engine.fillFocused(target, "示例".toCharArray(), { true }, true)
            assertTrue(result.succeeded && result.usedKeyboard)
            assertTrue(backend.requests.last().flag("allowKeyboard"))
        }
    }

    @Test fun loginFillRequiresTheCapturedCompleteFormAndReportsPartialWrites() = runBlocking {
        val unsupported = FakeBackend(canLogin = false)
        WindowsAccessibilityFill(unsupported).use { engine ->
            val target = assertNotNull(engine.capture())
            assertEquals(WindowsFillStatus.UNSUPPORTED, engine.fillLogin(target, charArrayOf('u'), charArrayOf('p'), { true }).status)
            assertEquals(1, unsupported.requests.size)
        }
        val backend = FakeBackend(canLogin = true).apply {
            fillResponse = buildJsonObject { put("status", "partial"); put("fieldsWritten", 1) }
        }
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            val result = engine.fillLogin(target, "synthetic-user".toCharArray(), "synthetic-pass".toCharArray(), { true })
            assertEquals(WindowsFillStatus.PARTIAL, result.status)
            assertEquals(1, result.fieldsWritten)
            assertFalse(result.succeeded)
            assertFalse(backend.requests.last().flag("allowKeyboard"))
        }
    }

    @Test fun blockedOwnShellCanUseRecentTargetButAnUnsupportedExternalApplicationClearsIt() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            backend.captureCode = "blocked"
            assertSame(target, engine.capture())
            backend.captureCode = "unsupported"
            assertNull(engine.capture())
            assertEquals(WindowsFillStatus.STALE_TARGET, engine.fillFocused(target, charArrayOf('x'), { true }).status)
        }
    }

    @Test fun oversizedAndNulContainingCredentialsAreRejectedBeforeHandshake() = runBlocking {
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            assertEquals(WindowsFillStatus.UNSUPPORTED, engine.fillFocused(target, CharArray(4097) { 'x' }, { true }).status)
            assertEquals(WindowsFillStatus.UNSUPPORTED, engine.fillFocused(target, charArrayOf('x', '\u0000'), { true }).status)
            assertEquals(1, backend.requests.size)
        }
    }

    @Test fun autoTypeRequiresAWholeSupportedRuleAndRevalidatesTheTarget() = runBlocking {
        val group = NativeKeePassGroup("g", null, "Root", "", false, true,
            NativeKeePassGroupOptions(defaultSequence = "{USERNAME}{TAB}{DELAY 70}{PASSWORD}{ENTER}"))
        val account = NativeKeePassEntry("id", "g", "Example", "", "", false, 0, true, passwordListEligible = true)
        val ws = NativeKeePassWorkspace("Test", "g", listOf(group), listOf(account), "rev", true, emptySet())
        val policy = NativeKeePassAutoType(rules = listOf(NativeKeePassWindowRule("*login ?", "")))
        val detail = NativeKeePassEntryDetail(account, emptyList(), emptyList(), emptyList(), null, "rev",
            options = NativeKeePassEntryOptions(autoType = policy))
        val title = "Test Login A"
        val plan = assertNotNull(autoTypePlan(ws, detail, title))
        assertEquals(group.options.defaultSequence, plan.sequence)
        assertNull(autoTypePlan(ws, detail, "Test Login AB"))
        assertNull(autoTypePlan(ws, detail.copy(historical = true), title))
        assertNull(autoTypePlan(ws.copy(revision = "new"), detail, title))
        assertNull(autoTypePlan(ws.copy(groups = listOf(group.copy(options = group.options.copy(autoType = NativeKeePassPolicy.DISABLED)))), detail, title))
        for (invalid in listOf("{PASSWORD}{X}", "{USERNAME}{ENTER}{PASSWORD}", "{PASSWORD}{DELAY 9999}", "{TAB}", "text")) {
            assertNull(KeePassAutoTypePlan.parse(invalid))
        }
        val backend = FakeBackend()
        WindowsAccessibilityFill(backend).use { engine ->
            val target = assertNotNull(engine.capture())
            val user = "fixture".toCharArray()
            val secret = "literal{ENTER}".toCharArray()
            assertTrue(engine.autoType(target, plan, user, secret) { true }.succeeded)
            assertEquals("autoType", backend.requests.last()["mode"]?.jsonPrimitive?.content)
            assertFalse(backend.requests.last().toString().contains("literal"))
            assertEquals("literal{ENTER}", backend.seenSecrets?.get("password")?.jsonPrimitive?.content)
            engine.cancel()
            assertEquals(WindowsFillStatus.STALE_TARGET, engine.autoType(target, plan, user, secret) { true }.status)
        }
    }

    @Test fun staticHelperNeverReadsExistingFieldValuesAndOnlyExplicitAutoTypeCanSubmit() {
        val script = checkNotNull(javaClass.getResourceAsStream("/windows/globalfill-uia.ps1")).use { it.bufferedReader().readText() }
        assertFalse(script.contains(".Current.Value"))
        assertFalse(script.contains("TextPattern"))
        assertFalse(script.contains("GetWindowText"))
        assertEquals(1, script.split("NavigationKey(13)").size - 1)
        assertTrue(script.substringBefore("NavigationKey(13)").substringAfterLast("if (\$autoType) {").contains("\$step -eq 'ENTER'"))
        assertTrue(script.contains("SetValue"))
    }

    private class FakeBackend(val canValue: Boolean = true, val canKeyboard: Boolean = true,
        val canLogin: Boolean = true) : WindowsAccessibilityBackend {
        val requests = mutableListOf<JsonObject>()
        var captureCode = "captured"
        var beforeSecrets: (() -> Unit)? = null
        var beforeCapture: (() -> Unit)? = null
        var seenSecrets: JsonObject? = null
        var secretBufferWasCleared = false
        var cancelled = false
        var fillResponse = buildJsonObject { put("status", "filled"); put("fieldsWritten", 1) }
        override suspend fun execute(request: JsonObject, secrets: (() -> ByteArray?)?, isCurrent: () -> Boolean): JsonObject {
            requests += request
            if (request["mode"]?.jsonPrimitive?.content == "capture") {
            beforeCapture?.invoke()
            return buildJsonObject {
                put("status", captureCode)
                putJsonObject("target") {
                    put("windowTitle", "Test Login A")
                    put("hwnd", "1001"); put("pid", 654321); put("processName", "SyntheticTarget"); put("startedTicks", "123456789")
                    put("canValue", canValue); put("canKeyboard", canKeyboard); put("canLogin", canLogin); put("isPassword", false)
                    putJsonArray("focusId") { add(42); add(43) }
                }
            }
            }
            beforeSecrets?.invoke()
            val bytes = if (isCurrent()) secrets?.invoke() else null
            if (bytes == null) return buildJsonObject { put("status", "revoked") }
            seenSecrets = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            bytes.fill(0)
            secretBufferWasCleared = bytes.all { it == 0.toByte() }
            return fillResponse
        }
        override fun cancel() { cancelled = true }
        override fun close() = Unit
    }
}
