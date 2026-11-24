package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.nativeSteamRaw
import kotlinx.coroutines.*
import kotlin.test.*

class NativeSteamGuardTest {
    private class Source : NativeSteamSource {
        override val key = "synthetic"
        override val name = "Synthetic source"
        override var current = true
        var checks = 0
        var gate: CompletableDeferred<Unit>? = null
        var started: CompletableDeferred<Unit>? = null
        val values by lazy {
            val payload = SteamMaFileParser.parse(nativeSteamRaw.toByteArray(),"synthetic.maFile")
            (1..20).map { NativeSteamAccount(this,it.toString(),payload,Unit,false) }
        }
        override suspend fun accounts() = values
        override suspend fun validateCurrent() { checks++; started?.complete(Unit); gate?.let { withContext(NonCancellable) { it.await() } } }
        override suspend fun validate(account: NativeSteamAccount) { check(current); check(account.owner === this) }
        override suspend fun saveSession(account: NativeSteamAccount, authenticated: SteamAuthenticatedSession) { error("Read only") }
    }
    @Test fun twentyAccountsShareOneWindowValidationAndOldCodeIsUnavailableAtRollover() = runBlocking {
        val source = Source(); var now = 59_000L
        val guard = NativeSteamGuard({ source.values }, { throw AssertionError(it) }, { 0 }, { false }, { now })
        assertTrue(guard.refresh()); assertEquals(20,guard.visible(59).size); assertEquals(1,source.checks)
        repeat(10) { assertTrue(guard.refresh()) }; assertEquals(1,source.checks)
        val previous = guard.visible(59).first().code
        val predicted = guard.visible(59).first().nextCode
        now = 60_000; assertTrue(guard.visible(60).isEmpty())
        assertTrue(guard.refresh()); assertEquals(2,source.checks); assertNotEquals(previous,guard.visible(60).first().code)
        assertEquals(predicted,guard.visible(60).first().code)
        source.current = false; assertTrue(guard.visible(60).isEmpty())
    }
    @Test fun nonCancellableClipboardCannotPublishAfterCallerCancellationOrDeadline() = runBlocking {
        for (timeout in listOf(false,true)) {
            val source=Source(); var publications=0; var rejections=0
            val guard=NativeSteamGuard({ source.values },{ rejections++ },{ 0 },{ false },{ 60_000 })
            val started=CompletableDeferred<Unit>(); val release=CompletableDeferred<Unit>()
            val clipboard=object:SensitiveClipboard {
                override suspend fun copySensitive(text:String,expiresAfterMillis:Long) { error("Unguarded") }
                override suspend fun copySensitiveIfCurrent(text:String,expiresAfterMillis:Long,current:()->Boolean):Boolean {
                    started.complete(Unit); withContext(NonCancellable) { release.await() }
                    if (!current()) return false
                    publications++; return true
                }
                override fun clearOwned()=Unit
                override fun close()=Unit
            }
            val pending=async(Dispatchers.Default) { guard.copy(source.values.first().id,clipboard) }
            try {
                withTimeout(10_000) { started.await() }
                if(timeout) delay(5200) else pending.cancel()
                release.complete(Unit)
                if(timeout) assertFalse(pending.await()) else assertFailsWith<CancellationException> { pending.await() }
                assertEquals(0,publications); assertEquals(if(timeout) 1 else 0,rejections)
            } finally { release.complete(Unit) }
        }
    }
    @Test fun openingDoesNotRevealAndCopyGeneratesNextCodeOnlyAtConfiguredExpiryBoundary() = runBlocking {
        val source = Source(); var now = 59_000L; var copied = ""
        val guard = NativeSteamGuard({ source.values }, { throw AssertionError(it) }, { 0 }, { true }, { now })
        assertTrue(guard.refresh()); val id = source.values.first().id
        assertTrue(guard.validate(id)); assertFalse(guard.isRevealed(id))
        assertTrue(guard.reveal(id)); assertTrue(guard.isRevealed(id))
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { error("Unguarded") }
            override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
                if (!current()) return false
                copied=text; return true
            }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        assertTrue(guard.copy(id,clipboard)); now=60_000; assertTrue(guard.refresh())
        assertEquals(guard.visible(60).first().code,copied)
        guard.clear(); assertFalse(guard.isRevealed(id)); assertTrue(guard.visible(60).isEmpty())
    }
    @Test fun nonCancellableSourceCheckCannotRepublishAfterClearOrFiveSecondDeadline() = runBlocking {
        for (timeout in listOf(false,true)) {
            val source = Source(); val release=CompletableDeferred<Unit>(); val started=CompletableDeferred<Unit>()
            source.gate=release; source.started=started; var rejected=0
            val guard=NativeSteamGuard({ source.values }, { rejected++ }, { 0 }, { false }, { 60_000 })
            val pending=async(Dispatchers.Default) { guard.refresh() }
            try {
                withTimeout(10_000) { started.await() }
                if (timeout) delay(5200) else guard.clear()
                release.complete(Unit); assertFalse(pending.await())
                assertTrue(guard.visible(60).isEmpty()); assertEquals(if(timeout) 1 else 0,rejected)
            } finally { release.complete(Unit) }
        }
    }
}
