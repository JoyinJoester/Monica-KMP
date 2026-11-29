package com.monicapass.kmp.passkey.hardware

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.passkey.PasskeySite
import com.monicapass.kmp.passkey.PasskeyTargetPicker
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import kotlin.test.*
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PasskeyTargetPickerTest {
    @Test fun physicalChoiceDoesNotStartOrFallbackToSoftware() = runDesktopComposeUiTest(width = 600, height = 800) {
        var software = 0; var hardware = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme { Surface(Modifier.fillMaxSize()) {
            PasskeyTargetPicker(PasskeySite("https://login.example.com", "example.com"), "fixture", true, true, true,
                { software++ }, { hardware++ }, {})
        } } } }
        onNodeWithText("https://login.example.com").assertIsDisplayed()
        onNodeWithTag("passkey_target_hardware").performClick()
        assertEquals(1, hardware); assertEquals(0, software)
    }
    @Test fun platformOnlyRequestHidesHardwareAndCancelDoesNotAuthenticate() = runDesktopComposeUiTest(width = 600, height = 800) {
        var cancelled = false; var performed = false
        setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme { Surface(Modifier.fillMaxSize()) {
            PasskeyTargetPicker(PasskeySite("https://example.com", "example.com"), "fixture", true, true, false,
                { performed = true }, { performed = true }, { cancelled = true })
        } } } }
        onNodeWithTag("passkey_target_hardware").assertDoesNotExist()
        onNodeWithTag("passkey_target_software").assertIsDisplayed()
        onNodeWithTag("passkey_target_cancel").performClick()
        assertTrue(cancelled); assertFalse(performed)
    }
}
