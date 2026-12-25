package com.monicapass.kmp.platform

import kotlinx.coroutines.runBlocking
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopSensitiveClipboardTest {
    @Test fun revokedSessionCannotRepublishThroughAnyCopyPath() = runBlocking {
        val clipboard = Clipboard("isolated")
        val service = DesktopSensitiveClipboard(clipboard)
        var active = true
        val configured = ConfiguredSensitiveClipboard(service, sessionCurrent = { active }) { 0L }
        try {
            configured.copySensitive("owned")
            active = false
            service.clearOwned()
            configured.copySensitive("late")
            assertEquals(false, configured.copySensitiveIfCurrent("late") { true })
            assertEquals(false, configured.copySensitiveUntil("late", 3000) { true })
            assertEquals("", clipboard.getData(DataFlavor.stringFlavor))
        } finally { service.close() }
        assertEquals(false, service.copySensitiveIfCurrent("closed") { true })
    }

    @Test fun failedPublicationRetainsOwnershipAndBusyClearRetriesOnlyItsOwnCopy() = runBlocking {
        val clipboard = object : Clipboard("isolated") {
            @Volatile var busy = false
            override fun setContents(contents: Transferable, owner: ClipboardOwner?) {
                if (busy) throw IllegalStateException("busy")
                super.setContents(contents, owner)
            }
        }
        val service = DesktopSensitiveClipboard(clipboard)
        try {
            service.copySensitive("first", 0)
            clipboard.busy = true
            kotlin.test.assertFailsWith<IllegalStateException> { service.copySensitive("rejected", 0) }
            service.clearOwned()
            clipboard.busy = false
            waitUntil { clipboard.getData(DataFlavor.stringFlavor) == "" }
            service.copySensitive("second", 0)
            clipboard.busy = true
            service.clearOwned()
            clipboard.busy = false
            clipboard.setContents(StringSelection("other"), null)
            Thread.sleep(180)
            assertEquals("other", clipboard.getData(DataFlavor.stringFlavor))
        } finally { service.close() }
    }

    @Test fun guardedPublicationPreservesOtherOwnersAndConfiguredExpiry() = runBlocking {
        val clipboard = Clipboard("guard-test")
        clipboard.setContents(StringSelection("original"), null)
        val service = DesktopSensitiveClipboard(clipboard)
        try {
            val configured = ConfiguredSensitiveClipboard(service) { 40L }
            assertEquals(false, configured.copySensitiveIfCurrent("revoked") { false })
            assertEquals("original", clipboard.getData(DataFlavor.stringFlavor))
            assertEquals(true, configured.copySensitiveIfCurrent("accepted") { true })
            assertEquals("accepted", clipboard.getData(DataFlavor.stringFlavor))
            waitUntil { clipboard.getData(DataFlavor.stringFlavor) == "" }
            clipboard.setContents(StringSelection("replacement"), null)
            assertEquals(false, configured.copySensitiveIfCurrent("revoked") { false })
            assertEquals("replacement", clipboard.getData(DataFlavor.stringFlavor))
        } finally { service.close() }
    }
    @Test
    fun configuredClipboardUsesPreferenceForDefaultCopies() = runBlocking {
        var receivedExpiry = 0L
        val delegate = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
                receivedExpiry = expiresAfterMillis
            }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        val configured = ConfiguredSensitiveClipboard(delegate) { 120_000L }

        configured.copySensitive("secret")

        assertEquals(120_000L, receivedExpiry)
    }

    @Test
    fun configuredClipboardPreservesDisabledExpiry() = runBlocking {
        var receivedExpiry = -1L
        val delegate = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
                receivedExpiry = expiresAfterMillis
            }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        val configured = ConfiguredSensitiveClipboard(delegate) { 0L }

        configured.copySensitive("secret")

        assertEquals(0L, receivedExpiry)
    }

    @Test
    fun expiryClearsOwnedContent() = runBlocking {
        val clipboard = Clipboard("test")
        val service = DesktopSensitiveClipboard(clipboard)
        try {
            service.copySensitive("secret", expiresAfterMillis = 40)
            assertEquals("secret", clipboard.getData(DataFlavor.stringFlavor))
            waitUntil { clipboard.getData(DataFlavor.stringFlavor) == "" }
        } finally {
            service.close()
        }
    }

    @Test
    fun expiryDoesNotClearContentCopiedByAnotherOwner() = runBlocking {
        val clipboard = Clipboard("test")
        val service = DesktopSensitiveClipboard(clipboard)
        try {
            service.copySensitive("secret", expiresAfterMillis = 40)
            clipboard.setContents(StringSelection("replacement"), null)
            Thread.sleep(100)
            assertEquals("replacement", clipboard.getData(DataFlavor.stringFlavor))
        } finally {
            service.close()
        }
    }

    @Test
    fun zeroExpiryKeepsOwnedContentUntilExplicitClear() = runBlocking {
        val clipboard = Clipboard("test")
        val service = DesktopSensitiveClipboard(clipboard)
        try {
            service.copySensitive("secret", expiresAfterMillis = 0)
            Thread.sleep(80)
            assertEquals("secret", clipboard.getData(DataFlavor.stringFlavor))

            service.clearOwned()
            assertEquals("", clipboard.getData(DataFlavor.stringFlavor))
        } finally {
            service.close()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for clipboard expiry" }
            Thread.sleep(10)
        }
    }
}
