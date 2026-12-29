package com.monicapass.kmp.platform

import com.monicapass.kmp.browser.BrowserNativeProtocol
import com.monicapass.kmp.browser.lockedBrowserReply
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.serialization.json.jsonObject
import kotlin.test.*

class DesktopLockedTrayTest {
    @Test fun nativeTrayReceivesOnlyWorkspaceLabelsAndValidatedShortcutCodes() {
        val directory = File(System.getProperty("java.io.tmpdir"))
        val settings = LockedTraySettings(DesktopFillTrayLabels(openMonica = "打开 Monica", search = "查找"),
            null, GlobalFillShortcut.parse("Ctrl+Shift+M"))
        val bytes = ByteArrayOutputStream().also { settings.write(DataOutputStream(it), directory) }.toByteArray()
        val input = DataInputStream(bytes.inputStream())
        fun text() = input.readNBytes(input.readInt()).decodeToString(throwOnInvalidSequence = true)
        assertEquals(1, input.readUnsignedByte())
        assertEquals(directory.canonicalPath, text())
        assertEquals("Local\\MonicaLockedTray-" + desktopSecretAccount(directory, "locked-tray-v1"), text())
        assertEquals(listOf("Monica", "Show fill", "打开 Monica", "查找", "Lock", "Exit"), List(6) { text() })
        assertContentEquals(byteArrayOf(0, 0, 6, 77), input.readAllBytes())
    }

    @Test fun failedCommitAndInterveningRestoreKeepOriginalOwner() {
        val gate = DesktopShowGate()
        val revision = gate.revision
        assertFailsWith<IOException> { gate.retire(revision) { throw IOException() } }
        gate.consume { true }
        assertFalse(gate.retire(revision) { fail("A pending restore must cancel retirement") })
        assertTrue(gate.retire(gate.revision) {})
        gate.consume { fail("The successor owns late requests") }
    }

    @Test fun lateSecondLaunchSurvivesUntilSuccessorListens() {
        val directory = Files.createTempDirectory("monica-tray-").toFile()
        try {
            val gate = DesktopShowGate()
            DesktopWorkspaceInstance.listenForShow(directory, gate) { fail("Retired listener") }.use {
                assertTrue(gate.retire(gate.revision) {})
                assertFalse(DesktopWorkspaceInstance.requestShow(directory, timeoutMillis = 120))
            }
            val restored = java.util.concurrent.CountDownLatch(1)
            DesktopWorkspaceInstance.listenForShow(directory, restored::countDown).use {
                assertTrue(restored.await(2, java.util.concurrent.TimeUnit.SECONDS))
            }
        } finally {
            directory.delete()
        }
    }

    @Test fun lockedBrowserCanOnlyCancelAndRejectsInvalidRequestIds() {
        fun message(id: String) = BrowserNativeProtocol.json.parseToJsonElement("""{
            "type":"request", "context":{}, "request":{
                "version":2, "id":"$id", "operation":"fill_login", "options":{}
            }
        }""").jsonObject
        val id = "abcdefghijklmnop"
        val expected = BrowserNativeProtocol.json.parseToJsonElement(
            """{"type":"result","id":"$id","ok":false,"error":"cancelled"}""")
        assertEquals(expected.jsonObject, lockedBrowserReply(message(id)))
        assertFailsWith<IllegalArgumentException> { lockedBrowserReply(message("short")) }
    }
}
