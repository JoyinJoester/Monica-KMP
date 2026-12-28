package com.monicapass.kmp.browser

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import org.junit.Test
import org.junit.Before
import org.junit.After
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class BrowserPasswordInteractionTest {
    private lateinit var previousLocale: Locale
    @Before fun preserveLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreLocale() { Locale.setDefault(previousLocale) }

    @Test fun browserSaveChangeAndCodeRequireExplicitProofWithActionAndOrigin() {
        val actions = listOf(
            Triple(BrowserLoginAction.Save("demo", "candidate-only"), true, "Save Password"),
            Triple(BrowserLoginAction.Save(null, "candidate-only"), false, "Change Password"),
            Triple(BrowserLoginAction.Read(BrowserLoginAction.Fill.OTP), false, "Autofill Verification Code"),
        )
        for ((action, creating, label) in actions) runDesktopComposeUiTest(width = 680, height = 850) {
            val proofs = mutableListOf<String>()
            val view = CredentialConfirmationViewState(
                phase = CredentialConfirmationPhase.VERIFY, kind = PasskeyOperationKind.ASSERT,
                site = PasskeySite("https://example.com", "example.com"),
                account = PasskeyCandidate("id", "demo", "Synthetic account", "example.com"),
            )
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.DARK) {
                        CredentialConfirmationContent(view, {}, {}, { proofs += it }, {}, {},
                            forPasswordFill = true, passwordAction = browserLoginLabel(action, creating))
                    }
                }
            }
            onNodeWithTag("credential_title").assertTextEquals(label)
            onNodeWithTag("credential_site").assertTextEquals("https://example.com")
            onNodeWithText("candidate-only", substring = true).assertDoesNotExist()
            onNodeWithTag("credential_verify").assertTextEquals(label).assertIsNotEnabled()
            onNodeWithTag("credential_password").performTextInput("synthetic-proof")
            onNodeWithTag("credential_verify").assertIsEnabled().performClick()
            assertEquals(listOf("synthetic-proof"), proofs)
        }
    }

    @Test fun browserFillSharesPillInputSelectionKeyboardAndExplicitVerification() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) runDesktopComposeUiTest(width = 680, height = 850) {
        val account = PasskeyCandidate("synthetic", "synthetic-user", "Synthetic account", "example.com", "Bitwarden · synthetic@vault.test · https://vault.test")
        val initial = CredentialConfirmationViewState(CredentialConfirmationPhase.CHOOSE, PasskeyOperationKind.ASSERT,
            PasskeySite("https://example.com", "example.com"), listOf(account))
        val view = mutableStateOf(initial); val proofs = mutableListOf<String>(); var cancelled = false
        setContent {
            MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) {
                CredentialConfirmationContent(view.value, { id -> assertEquals(account.id, id)
                    view.value = initial.copy(phase = CredentialConfirmationPhase.VERIFY, account = account, candidates = emptyList()) }, {},
                    { proofs += it }, { cancelled = true }, {}, forPasswordFill = true)
            } }
        }
        onNodeWithTag("credential_title").assertIsDisplayed()
        if (language == VaultLanguage.ENGLISH) onNodeWithTag("credential_title").assertTextEquals("Verify to Autofill")
        onNodeWithText(account.sourceName!!).assertIsDisplayed()
        onNodeWithTag("credential_continue").assertIsNotEnabled()
        onNodeWithTag("credential_search").performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
        onNodeWithText(account.sourceName!!).assertIsDisplayed()
        onNodeWithTag("credential_password").assertIsFocused().performTextInput("synthetic-proof")
        onNodeWithTag("credential_password").performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("synthetic-proof"), proofs)
        onNodeWithTag("credential_password").performKeyInput { pressKey(Key.Escape) }
        assertTrue(cancelled)
        }
    }
}
