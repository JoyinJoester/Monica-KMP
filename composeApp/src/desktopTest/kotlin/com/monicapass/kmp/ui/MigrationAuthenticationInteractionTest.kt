package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.AnnotatedString
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultRecoveryQuestions
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.screens.VaultAuthenticationFlow
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** UI actions exercise the real authentication state holder and encrypted storage. */
@OptIn(ExperimentalTestApi::class)
class MigrationAuthenticationInteractionTest {
    @Test
    fun mismatchedConfirmationReturnsToSetupAndOnlyMatchingConfirmationCreatesVault() {
        MigrationInteractionFixture().use { fixture ->
            runDesktopComposeUiTest(width = 520, height = 850) {
                setContent {
                    val state = fixture.rememberState()
                    MaterialTheme {
                        if (state.isInitialized) {
                            if (state.isUnlocked) Text("Synthetic vault unlocked") else VaultAuthenticationFlow(state)
                        }
                    }
                }
                await(hasText("Set Up Password"))
                field("Confirm Master Password").assertDoesNotExist()
                field("Master Password").performTextInput(OLD_PASSWORD)
                onNodeWithText("Set Up Password").performClick()
                await(hasText("Confirm Master Password") and hasSetTextAction())
                assertFalse(fixture.vaultFile.exists(), "The first stage must not create the vault")
                field("Confirm Master Password").performTextInput("does-not-match")
                onNodeWithText("Confirm").performClick()
                await(hasText("Set Up Password"))
                onNodeWithText("Passwords do not match").assertIsDisplayed()
                field("Confirm Master Password").assertDoesNotExist()
                assertFalse(fixture.vaultFile.exists(), "Rejected confirmation must not create storage")

                // A mismatch returns to the password stage and retains the original first input.
                onNodeWithText("Set Up Password").performClick()
                await(hasText("Confirm Master Password") and hasSetTextAction())
                field("Confirm Master Password").performTextInput(OLD_PASSWORD)
                onNodeWithText("Confirm").performClick()
                await(hasText("Synthetic vault unlocked"))
                assertTrue(fixture.vaultFile.isFile)
            }
            val cold = fixture.newService()
            try {
                runBlocking { assertIs<VaultOpenResult.Success>(cold.unlock(OLD_PASSWORD)) }
            } finally { cold.close() }
        }
    }

    @Test
    fun recoveryRejectsWrongAnswersAndMismatchedPasswordThenReopensOriginalRecord() {
        MigrationInteractionFixture().use { fixture ->
            seedRecoveryVault(fixture)
            val before = fixture.vaultFile.readBytes()
            runDesktopComposeUiTest(width = 560, height = 1000) {
                authenticationContent(fixture)
                await(hasText("Forgot Password?"))
                onNodeWithText("Forgot Password?").performClick()
                await(hasText("Verify Answers"))
                captureRecovery("verify-answers")
                answer(0).performTextInput("wrong answer")
                answer(1).performTextInput(SECOND_ANSWER)
                button("Verify Answers").performScrollTo().performClick()
                await(hasText("Incorrect answers. Please try again."))
                assertFalse(fixture.service.isUnlocked)
                assertContentEquals(before, fixture.vaultFile.readBytes())

                answer(0).performScrollTo().performTextReplacement("  ${FIRST_ANSWER.uppercase()}  ")
                button("Verify Answers").performScrollTo().performClick()
                await(hasText("New Password") and hasSetTextAction())
                field("Current Password").assertDoesNotExist()
                captureRecovery("reset-password")
                field("New Password").performTextInput(NEW_PASSWORD)
                field("Confirm New Password").performTextInput("different-new-password")
                button("Reset Password").performClick()
                onNodeWithText("Password Reset Successful").assertDoesNotExist()
                assertContentEquals(before, fixture.vaultFile.readBytes(), "Mismatch must not rewrap the vault")

                field("Confirm New Password").performTextReplacement(NEW_PASSWORD)
                button("Reset Password").performClick()
                await(hasText("Password Reset Successful"))
                assertFalse(fixture.service.isUnlocked, "Recovery changes the credential and returns to locked login")
                onNodeWithText("OK").performClick()
                await(hasText("Unlock"))
                field("Master Password").performTextInput(NEW_PASSWORD)
                button("Unlock").performClick()
                await(hasText("Synthetic vault unlocked"))
                assertEquals(ORIGINAL_SECRET, runBlocking { fixture.service.getAll().single().password })
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.InvalidCredentials>(cold.unlock(OLD_PASSWORD))
                    assertIs<VaultOpenResult.Success>(cold.unlock(NEW_PASSWORD))
                    val original = cold.getAll().single()
                    assertEquals("recovery-original", original.id)
                    assertEquals(ORIGINAL_SECRET, original.password)
                }
            } finally { cold.close() }
            assertFalse(fixture.vaultFile.readText().contains(ORIGINAL_SECRET))
        }
    }

    @Test
    fun backgroundDiscardsVerifiedRecoveryRouteAndReturningRequiresAnswersAgain() {
        MigrationInteractionFixture().use { fixture ->
            seedRecoveryVault(fixture)
            val before = fixture.vaultFile.readBytes()
            val resumed = mutableStateOf(true)
            runDesktopComposeUiTest(width = 560, height = 1000) {
                setContent {
                    val state = fixture.rememberState()
                    MaterialTheme {
                        CompositionLocalProvider(LocalAppResumed provides resumed.value) {
                            if (state.isInitialized) VaultAuthenticationFlow(state)
                        }
                    }
                }
                await(hasText("Forgot Password?"))
                onNodeWithText("Forgot Password?").performClick()
                await(hasText("Verify Answers"))
                answer(0).performTextInput(FIRST_ANSWER)
                answer(1).performTextInput(SECOND_ANSWER)
                button("Verify Answers").performScrollTo().performClick()
                await(hasText("New Password") and hasSetTextAction())
                field("New Password").performTextInput("discarded-draft")
                runOnIdle { resumed.value = false }
                await(hasText("Unlock"))
                runOnIdle { resumed.value = true }
                field("New Password").assertDoesNotExist()
                onNodeWithText("Forgot Password?").performClick()
                await(hasText("Verify Answers"))
                answer(0).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
                answer(1).assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
                button("Verify Answers").assertIsNotEnabled()
                onNodeWithContentDescription("Back").performClick()
                await(hasText("Unlock"))
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    @Test
    fun threeIncorrectAnswerPairsDisableVerificationWithoutChangingVault() {
        MigrationInteractionFixture().use { fixture ->
            seedRecoveryVault(fixture)
            val before = fixture.vaultFile.readBytes()
            runDesktopComposeUiTest(width = 560, height = 1050) {
                authenticationContent(fixture)
                await(hasText("Forgot Password?"))
                onNodeWithText("Forgot Password?").performClick()
                await(hasText("Verify Answers"))
                answer(0).performTextInput("wrong-first")
                answer(1).performTextInput("wrong-second")
                repeat(3) { attempt ->
                    button("Verify Answers").performScrollTo().performClick()
                    await(hasText("Attempts: ${attempt + 1} of 3"))
                }
                button("Verify Answers").assertIsNotEnabled()
                button("Back to Login").performScrollTo().performClick()
                await(hasText("Unlock"))
                assertFalse(fixture.service.isUnlocked)
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    private fun seedRecoveryVault(fixture: MigrationInteractionFixture) = runBlocking {
        assertIs<VaultCreateResult.Success>(fixture.service.create(OLD_PASSWORD))
        fixture.service.upsert(VaultEntry("recovery-original", "Original synthetic account", "synthetic@example.invalid", ORIGINAL_SECRET))
        fixture.service.setRecoveryQuestions(VaultRecoveryQuestions(1, 10_000, secondCustomText = "Synthetic second question?"), FIRST_ANSWER, SECOND_ANSWER)
        fixture.service.lock()
    }

    private fun ComposeUiTest.authenticationContent(fixture: MigrationInteractionFixture) {
        setContent {
            val state = fixture.rememberState()
            MaterialTheme {
                if (state.isInitialized) {
                    if (state.isUnlocked) Text("Synthetic vault unlocked") else VaultAuthenticationFlow(state)
                }
            }
        }
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label))
    private fun ComposeUiTest.button(label: String) = onNode(hasClickAction() and hasText(label))
    private fun ComposeUiTest.answer(index: Int) = onAllNodes(hasSetTextAction() and hasText("Your Answer"))[index]

    private fun ComposeUiTest.captureRecovery(name: String) {
        val root = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val file = java.io.File(root, "recovery/$name.png").apply { parentFile.mkdirs() }
        val bitmap = onRoot().captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", file))
    }

    private companion object {
        const val OLD_PASSWORD = "Migration-Old-Synthetic-2026!"
        const val NEW_PASSWORD = "Migration-New-Synthetic-2026!"
        const val FIRST_ANSWER = "synthetic first answer"
        const val SECOND_ANSWER = "synthetic second answer"
        const val ORIGINAL_SECRET = "Recovery-Retains-Synthetic-Secret!"
    }
}
