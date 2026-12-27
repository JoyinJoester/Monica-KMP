package com.monicapass.kmp.platform

import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.MigrationInteractionFixture
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DesktopClientAccessTest {
    @Test fun realSourceChannelPinsTheFieldAndSessionAndSupportsIndependentClients() = runBlocking {
        MigrationInteractionFixture().use { fixture ->
            val scope=CoroutineScope(SupervisorJob()+DesktopCliUiDispatcher)
            val state=withContext(DesktopCliUiDispatcher) { VaultAppState(fixture.service,scope,System::currentTimeMillis).also {it.initialize()} }
            val owner=DesktopCommandOwner(File(fixture.directory,"owner")){state}
            val manager=DesktopClientAccess(packagedProxyForTest(),File(fixture.directory,"clients"),{state},owner)
            try {
                withTimeout(20_000) { while(!state.isInitialized) delay(20) }
                withContext(DesktopCliUiDispatcher) { state.createVault("synthetic-owner-password","synthetic-owner-password") }
                withTimeout(20_000) { while(!state.isUnlocked) delay(20) }
                withContext(DesktopCliUiDispatcher) { owner.start() }
                var token="synthetic-service-key-798012"
                val entry=ClientCredentialEntry("one","Selected record")
                val field=ClientCredentialField("key","API Key")
                val source=ClientCredentialSource("fixture","Source",{true},{listOf(entry)},{listOf(field)},{_,_->token})
                fun request(name:String)=ClientAccessRequest(name,"github","https://api.github.com/","openai",listOf("fixture/repo"),listOf("list_issues","get_issue"),60,60,100,"write")
                val first=withContext(DesktopCliUiDispatcher) { manager.authorize(source,entry,field,request("first")) }
                val second=withContext(DesktopCliUiDispatcher) { manager.authorize(source,entry,field,request("second")) }
                assertTrue(first.process.isAlive && second.process.isAlive)
                for(session in listOf(first,second)) {
                    session.directory.walkTopDown().filter { it.isFile }.forEach { assertFalse(it.readText().contains(token)) }
                }
                withContext(DesktopCliUiDispatcher) { first.stop() }
                assertTrue(first.process.waitFor(5,TimeUnit.SECONDS));assertTrue(second.process.isAlive)
                withContext(DesktopCliUiDispatcher) { token="synthetic-replaced-key-124509" }
                assertTrue(withContext(Dispatchers.IO) { second.process.waitFor(6,TimeUnit.SECONDS) },"changed credential kept old client alive")
                val third=withContext(DesktopCliUiDispatcher) { manager.authorize(source,entry,field,request("third")) }
                val oldPermission=owner.permission()
                withContext(DesktopCliUiDispatcher) { owner.close();owner.start() }
                assertFalse(oldPermission())
                assertTrue(withContext(Dispatchers.IO) { third.process.waitFor(6,TimeUnit.SECONDS) },"old service survived owner replacement")

                // Hold the real gateway's first credential check, before it can publish a ready session.
                val checking = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                var reads = 0
                val slow = ClientCredentialSource("slow", "Delayed source", { true }, { listOf(entry) }, { listOf(field) }, { _, _ ->
                    if (++reads == 2) {
                        checking.complete(Unit)
                        resume.await()
                    }
                    token
                })
                val pending = async(DesktopCliUiDispatcher) {
                    runCatching { manager.authorize(slow, entry, field, request("pending")) }
                }
                try {
                    withTimeout(10_000) { checking.await() }
                    withContext(DesktopCliUiDispatcher) {
                        val descriptors = manager.directory.listFiles().orEmpty().filter { it.name.startsWith("desktop-session-") }
                        assertEquals(1, descriptors.size)
                        state.desktopSessionInvalidation = { owner.close(); manager.close() }
                        state.lock()
                        assertFalse(descriptors.single().exists())
                        assertTrue(manager.sessions.isEmpty())
                    }
                } finally {
                    resume.complete(Unit)
                }
                assertTrue(withTimeout(5_000) { pending.await() }.isFailure)
                assertEquals(2, reads)
            } finally {
                withContext(DesktopCliUiDispatcher) { manager.close();owner.close() }
                scope.cancel()
            }
        }
    }
}
