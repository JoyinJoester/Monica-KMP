package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeBarcodeImage
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.*
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Test
import kotlin.test.*

/** Verify actual QR pixels after layout/clipping, without exporting to the user's filesystem. */
@OptIn(ExperimentalTestApi::class)
class AuthenticatorQrDialogTest {
    @Test fun compactQrRemainsScannableAndActionsWork() = verify(480, 1f, VaultThemeMode.LIGHT)
    @Test fun largeTextDarkQrRemainsScannableAndActionsWork() = verify(1000, 1.5f, VaultThemeMode.DARK)

    private fun verify(width: Int, scale: Float, theme: VaultThemeMode) = runDesktopComposeUiTest(width = width, height = 820) {
        var opened by mutableStateOf(true)
        var saves = 0
        val item = VaultSecureItem("synthetic-qr", VaultSecureItemType.AUTHENTICATOR, "Example authenticator",
            authenticator = VaultAuthenticatorData(secret = "JBSWY3DPEHPK3PXP", issuer = "Example", accountName = "test@example.invalid"))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(theme) {
                    Surface(Modifier.fillMaxSize()) {
                        if (opened) AuthenticatorQrDialog(item, onDismiss = { opened = false }, onSave = { saves++ })
                    }
                } }
            }
        }
        waitForIdle()
        val dialog = onNode(isDialog())
        dialog.assertExists()
        try {
            waitUntil(conditionDescription = "render the exportable QR image", timeoutMillis = 15_000) {
                onAllNodesWithContentDescription("Show QR code").fetchSemanticsNodes().isNotEmpty()
            }
        } catch (failure: ComposeTimeoutException) {
            runCatching { dialog.capturePageDesign("diagnostic-qr-${theme.name.lowercase()}-$scale") }
            throw AssertionError(dialog.printToString(), failure)
        }
        val bitmap = onNodeWithContentDescription("Show QR code").performScrollTo().captureToImage().toAwtImage()
        val bytes = ByteArrayOutputStream().use { ImageIO.write(bitmap, "png", it); it.toByteArray() }
        try {
            val decoded = assertNotNull(decodeBarcodeImage(bytes)).rawValue
            assertTrue(decoded.startsWith("otpauth://totp/"))
            assertTrue(decoded.contains("secret=JBSWY3DPEHPK3PXP"))
            assertTrue(decoded.contains("issuer=Example"))
        } finally { bytes.fill(0); bitmap.flush() }
        onNodeWithText("Save").performScrollTo().assertIsDisplayed().assertIsEnabled()
        onNode(isDialog()).capturePageDesign("authenticator-qr-${theme.name.lowercase()}-$scale")
        onNodeWithText("Save").performClick()
        assertEquals(1, saves)
        onNodeWithText("Close").performScrollTo().assertIsDisplayed().performClick()
        onNode(isDialog()).assertDoesNotExist()
    }
}
