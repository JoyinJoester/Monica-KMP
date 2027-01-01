package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.globalfill.*
import java.io.File
import java.nio.file.Files
import org.junit.Test
import kotlin.test.*

class DesktopGlobalFillPolicyTest {
    @Test fun hintsOnlyRecognizeWritableNativePasswordEdits() {
        assertTrue(isPasswordEdit("Edit", 0x20))
        assertTrue(isPasswordEdit("WindowsForms10.EDIT.app.0.123", 0x502000A0))
        assertFalse(isPasswordEdit("Edit", 0x820))
        assertFalse(isPasswordEdit("Edit", 0x80))
        assertFalse(isPasswordEdit("Chrome_RenderWidgetHostHWND", 0x20))
    }

    @Test fun queuedPassiveCapturesCannotRegainAuthorizationAfterPopupAndFillTransitions() {
        val gate = DesktopGlobalFillActivityGate()
        val beforeCapture = gate.passiveAuthorization()
        assertTrue(beforeCapture())
        gate.beginCapture(1)
        assertFalse(beforeCapture())
        gate.endCapture(1)
        assertFalse(beforeCapture())
        val beforePopup = gate.passiveAuthorization()
        assertTrue(beforePopup())
        gate.popupOpened()
        assertFalse(beforePopup())
        gate.beginFill()
        gate.popupClosed()
        val duringFill = gate.passiveAuthorization()
        assertFalse(duringFill())
        gate.endFill()
        assertFalse(beforePopup())
        assertFalse(duringFill())
        assertTrue(gate.passiveAuthorization()())
    }

    @Test fun earlierCaptureCompletionAndOneFillCompletionCannotOpenAnotherActiveOperation() {
        val gate = DesktopGlobalFillActivityGate()
        gate.beginCapture(1)
        gate.beginCapture(2)
        gate.endCapture(1)
        assertFalse(gate.passiveAuthorization()())
        gate.endCapture(2)
        gate.beginFill()
        gate.beginFill()
        gate.endFill()
        assertTrue(gate.filling)
        assertFalse(gate.passiveAuthorization()())
        gate.endFill()
        assertFalse(gate.filling)
        assertTrue(gate.passiveAuthorization()())
    }

    @Test fun interruptedNativeOutcomesSurviveSessionChangesUntilTheNextPopupConsumesTheReminder() {
        val reminder = DesktopGlobalFillOutcomeReminder()
        val session = DesktopGlobalFillSessionGate()
        assertFalse(reminder.consume())
        session.update(true, 1)
        reminder.interrupted()
        session.update(false, 2)
        session.update(true, 3)
        reminder.observe(WindowsFillStatus.FILLED)
        assertTrue(reminder.consume())
        assertFalse(reminder.consume())
        listOf(WindowsFillStatus.PARTIAL, WindowsFillStatus.TIMEOUT, WindowsFillStatus.FAILED,
            WindowsFillStatus.CANCELLED, WindowsFillStatus.SESSION_REVOKED).forEach {
            reminder.observe(it)
            assertTrue(reminder.consume())
        }
        reminder.observe(WindowsFillStatus.STALE_TARGET)
        reminder.observe(WindowsFillStatus.UNSUPPORTED)
        assertFalse(reminder.consume())
    }

    @Test fun metadataIncludesAccountsBeyondThePreviousTenThousandLimit() {
        val entries = (0..10_005).map { VaultEntry("$it", "Synthetic $it", "synthetic", "synthetic") }
        val metadata = globalFillAccounts(entries, emptyList())
        assertEquals(entries.size, metadata.size)
        assertEquals(entries.last().id, metadata.last().id)
    }

    @Test fun lockAndEveryNewUnlockVersionPermanentlyRevokePreviouslyChosenOperations() {
        val gate = DesktopGlobalFillSessionGate()
        assertFalse(gate.authorization()())
        gate.update(true, 1)
        val original = gate.authorization()
        assertTrue(original())
        assertFalse(gate.update(true, 1))
        assertTrue(original())
        gate.update(false, 2)
        assertFalse(original())
        gate.update(true, 3)
        assertFalse(original())
        val next = gate.authorization()
        assertTrue(next())
        gate.update(true, 4)
        assertFalse(next())
    }

    @Test fun popupMetadataDoesNotContainUsernamesPasswordsOrOtpSecretsAndExcludesUnsupportedRows() {
        val entry = VaultEntry("id", "Synthetic title", "SYNTHETIC-USERNAME-PRIVATE", "SYNTHETIC-PASSWORD-PRIVATE",
            hasAuthenticator = true, authenticatorKey = "JBSWY3DPEHPK3PXP")
        val result = globalFillAccounts(listOf(entry, entry.copy(id = "deleted", isDeleted = true),
            entry.copy(id = "ssh", loginType = VaultEntry.LOGIN_TYPE_SSH_KEY), entry.copy(id = "archived", isArchived = true)), emptyList())
        assertEquals(listOf("id"), result.map { it.id })
        val metadata = result.toString()
        assertFalse(metadata.contains(entry.username)); assertFalse(metadata.contains(entry.password)); assertFalse(metadata.contains(entry.authenticatorKey))
        assertTrue(result.single().hasOtp)
        val searchable = entry.copy(websites = listOf("first.invalid", "second.invalid"), appName = "ExampleApp")
        val rows = listOf(searchable, searchable.copy(id = "deleted", isDeleted = true),
            searchable.copy(id = "archived", isArchived = true), searchable.copy(id = "ssh", loginType = VaultEntry.LOGIN_TYPE_SSH_KEY))
        fun search(text: String) = matchingFillIds(rows, emptyList(), text, emptyMap())
        assertEquals(setOf("local:id"), search("=vault:Monica second.invalid ExampleApp ${entry.username}"))
        assertTrue(search(entry.password).isEmpty())
        assertTrue(search(entry.authenticatorKey).isEmpty())
    }

    @Test fun currentTotpUsesExistingGeneratorButHotpAndAmbiguousBindingsAreRejected() {
        val entry = VaultEntry("id", "Synthetic title", "synthetic", "synthetic", hasAuthenticator = true,
            authenticatorKey = "otpauth://totp/Synthetic?secret=JBSWY3DPEHPK3PXP&algorithm=SHA256&digits=8&period=60")
        val data = assertNotNull(globalFillOtpData(entry, emptyList()))
        assertEquals(8, generateVaultOtp(data, 1_700_000_000).length)
        assertEquals("SHA256", data.algorithm); assertEquals(60, data.period)
        val hotp = entry.copy(authenticatorKey = "otpauth://hotp/Synthetic?secret=JBSWY3DPEHPK3PXP&counter=5")
        assertNull(globalFillOtpData(hotp, emptyList()))
        val conflicting = VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "Synthetic linked OTP",
            authenticator = VaultAuthenticatorData("KRUGS4ZANFZSAYJA", boundPasswordId = entry.id))
        assertNull(globalFillOtpData(entry, listOf(conflicting)))
        assertNull(globalFillOtpData(entry.copy(authenticatorKey = "otpauth://bad/Synthetic?secret=JBSWY3DPEHPK3PXP"), emptyList()))
    }

    @Test fun shortcutPreferenceStoresOnlyValidatedMetadataAndPreservesUnusableTargets() {
        val directory = Files.createTempDirectory("monica-global-fill-policy-").toFile()
        try {
            val file = File(directory, "shortcut.txt")
            val store = DesktopGlobalFillPreferences(file)
            assertNull(store.read())
            assertTrue(store.write(GlobalFillShortcut.DEFAULT))
            assertEquals("Ctrl+Alt+Space", file.readText())
            assertEquals(GlobalFillShortcut.DEFAULT, store.read())
            file.writeText("unknown " + "x".repeat(300))
            val original = file.readBytes()
            assertNull(store.read()); assertContentEquals(original, file.readBytes())
            val collision = File(directory, "directory-collision").apply { mkdir() }
            assertFalse(DesktopGlobalFillPreferences(collision).write(GlobalFillShortcut.DEFAULT))
            assertTrue(collision.isDirectory); assertTrue(collision.listFiles().orEmpty().isEmpty())
        } finally {
            check(directory.name.startsWith("monica-global-fill-policy-"))
            directory.deleteRecursively()
        }
    }
}
