package com.monicapass.kmp.ui.providers

import androidx.compose.ui.test.*
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class KeePassComparisonInteractionTest {
    private class Source(var bytes: ByteArray = byteArrayOf()) : KeePassSource {
        override val writable = true
        var rev = 0
        override suspend fun read() = KeePassSourceSnapshot(bytes.copyOf(), rev.toString())
        override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(bytes.isEmpty()); ensureActive(); bytes = newBytes.copyOf(); return (++rev).toString()
        }
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(expectedRevision == rev.toString() && bytes.contentEquals(previousBytes)); ensureActive(); bytes = newBytes.copyOf(); return (++rev).toString()
        }
    }

    @Test fun selectRightMaskConflictRequireChoiceAndOpenSavedCopy() {
        val left = Source(); val right = Source(); val output = Source()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        var leftSelected = false
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String): KeePassSource = when (location) { "left" -> left; "right" -> right; "output" -> output; else -> error("Unexpected selection") }
            override suspend fun choose(create: Boolean): LocalKeePassSelection {
                val name = if (create) "output" else if (leftSelected) "right" else "left".also { leftSelected = true }
                return LocalKeePassSelection(name, name, source(name))
            }
        }
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway)
        val state = app.providers; val password = "synthetic-compare"
        fun title(value: String) = NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Example", false), NativeKeePassField("Password", value, true)))
        try {
            val id = runBlocking {
                val a = JvmNativeKeePassSession(left); val first = a.create("Fixture", KdbxCredentials(password))
                val added = a.createEntry(first.rootGroupId, title("before-secret")).entries.single().id
                a.lock(); right.bytes = left.bytes.copyOf()
                val b = JvmNativeKeePassSession(right); b.open(KdbxCredentials(password)); b.updateEntry(added, title("after-secret")); b.lock()
                vault.create("synthetic-local-master"); state.hydrate(); state.show()
                state.chooseKeePass(false, "left", password)
                withTimeout(30_000) { while (state.busy) delay(5) }; assertNull(state.problem)
                added
            }
            val originalLeft = left.bytes.copyOf(); val originalRight = right.bytes.copyOf()
            runDesktopComposeUiTest(width = 1100, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { KeePassComparisonAction(state) } } }
                onNodeWithTag("keepass-compare").performClick()
                waitUntil(timeoutMillis = 30_000) { state.comparisonTarget == "right" && !state.busy }
                onNodeWithTag("keepass-compare-auth").performTextInput(password)
                onNodeWithTag("keepass-compare-start").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy && state.comparisonPlan != null }
                onNodeWithTag("keepass-compare-preview").assertIsNotEnabled()
                onNodeWithText("after-secret", substring = true).assertDoesNotExist()
                onNodeWithTag("keepass-compare-entry:$id-RIGHT").performScrollTo().performClick()
                onNodeWithTag("keepass-compare-preview").performClick()
                onNodeWithTag("keepass-compare-password").performTextInput("output-secret")
                onNodeWithTag("keepass-compare-write").assertIsNotEnabled()
                onNodeWithTag("keepass-compare-repeat").performTextInput("output-secret")
                onNodeWithTag("keepass-compare-write").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy && state.localConnection?.location == "output" }
                assertNull(state.problem); assertNull(state.comparisonPlan)
            }
            assertContentEquals(originalLeft, left.bytes); assertContentEquals(originalRight, right.bytes)
        } finally { state.lock(); scope.cancel(); vault.close() }
    }
}
