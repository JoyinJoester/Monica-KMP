package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.MonicaActionConfirmationDialog
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.MonicaPasswordVerificationDialog
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3ExpressiveApi::class)
class DesktopExpressiveMotionFrameTest {
    @Test fun expandableBodyAnimatesContinuouslyAndReversesMidFlightWhileReducedMotionSnaps() =
        runDesktopComposeUiTest(width = 360, height = 360) {
            var expanded by mutableStateOf(false)
            var reduced by mutableStateOf(false)
            mainClock.autoAdvance = false
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = reduced) {
                        Surface(Modifier.fillMaxSize()) {
                            val clock = rememberMonicaExpansionClock(expanded = expanded, reduceAnimations = reduced)
                            Box(Modifier.fillMaxSize()) {
                                Column(Modifier.fillMaxWidth().padding(16.dp).testTag("expand_host")) {
                                    Text("Header")
                                    MonicaExpandableBody(clock = clock, interactive = expanded) {
                                        Box(Modifier.fillMaxWidth().height(120.dp).testTag("expand_child")) {
                                            Text("Expanded body")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val host = onNodeWithTag("expand_host")
            val collapsedHeight = host.getUnclippedBoundsInRoot().let { it.bottom - it.top }

            runOnIdle { expanded = true }
            mainClock.advanceTimeBy(48)
            val midExpand = host.getUnclippedBoundsInRoot().let { it.bottom - it.top }
            mainClock.advanceTimeBy(600)
            val fullHeight = host.getUnclippedBoundsInRoot().let { it.bottom - it.top }
            assertTrue(midExpand > collapsedHeight && midExpand < fullHeight, "Height must progress smoothly: $collapsedHeight -> $midExpand -> $fullHeight")

            runOnIdle { expanded = false }
            mainClock.advanceTimeBy(48)
            val midCollapse = host.getUnclippedBoundsInRoot().let { it.bottom - it.top }
            assertTrue(midCollapse < fullHeight && midCollapse > collapsedHeight, "Collapse must move through intermediate heights")
            runOnIdle { expanded = true }
            mainClock.advanceTimeBy(600)
            assertEquals(fullHeight, host.getUnclippedBoundsInRoot().let { it.bottom - it.top })

            runOnIdle { reduced = true; expanded = false }
            mainClock.advanceTimeByFrame()
            assertEquals(collapsedHeight, host.getUnclippedBoundsInRoot().let { it.bottom - it.top })
            mainClock.autoAdvance = true
        }

    @Test fun morphingMedallionAnimatesBetweenPolygonsAndSnapsWhenReduced() =
        runDesktopComposeUiTest(width = 200, height = 200) {
            var active by mutableStateOf(false)
            var reduced by mutableStateOf(false)
            mainClock.autoAdvance = false
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = reduced) {
                        Surface(Modifier.fillMaxSize()) {
                            Box(Modifier.padding(24.dp)) {
                                MonicaMorphingMedallion(
                                    icon = MonicaIcons.Field.security,
                                    active = active,
                                    containerColor = if (active) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = if (active) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                    idlePolygon = MaterialShapes.Cookie7Sided,
                                    activePolygon = MaterialShapes.SoftBurst,
                                    size = 72.dp,
                                    reduceAnimations = reduced,
                                    modifier = Modifier.testTag("medallion"),
                                )
                            }
                        }
                    }
                }
            }
            val node = onNodeWithTag("medallion")
            runOnIdle { active = true }
            val frames = (1..6).map {
                mainClock.advanceTimeBy(32)
                pixels(node.captureToImage()).contentHashCode()
            }
            assertTrue(frames.distinct().size >= 3, "Medallion morph must animate through distinct frames")

            runOnIdle { reduced = true; active = false }
            mainClock.advanceTimeByFrame()
            val settled = pixels(node.captureToImage())
            mainClock.advanceTimeBy(400)
            assertContentEquals(settled, pixels(node.captureToImage()))
            mainClock.autoAdvance = true
        }

    @Test fun verificationDialogShowsTargetErrorAndGuardsBusyState() =
        runDesktopComposeUiTest(width = 640, height = 640) {
            var password by mutableStateOf("")
            var error by mutableStateOf<String?>(null)
            var busy by mutableStateOf(false)
            var confirmed = 0
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.DARK) {
                        MonicaPasswordVerificationDialog(
                            title = "Verify your identity",
                            password = password,
                            onPasswordChange = { password = it; error = null },
                            passwordLabel = "Master Password",
                            confirmLabel = "Delete",
                            cancelLabel = "Cancel",
                            onConfirm = { confirmed++ },
                            onDismiss = {},
                            targetTitle = "Example Account",
                            targetMeta = "alice@example.invalid",
                            destructive = true,
                            busy = busy,
                            errorMessage = error,
                        )
                    }
                }
            }
            onNodeWithTag("monica_verification_dialog").assertIsDisplayed()
            onNodeWithText("Example Account").assertIsDisplayed()
            onNodeWithTag("monica_verification_confirm").assertIsNotEnabled()
            onNodeWithTag("monica_verification_password").performTextInput("Synthetic-Secret!")
            onNodeWithTag("monica_verification_confirm").performClick()
            assertEquals(1, confirmed)
            runOnIdle { error = "Wrong master password" }
            onNodeWithTag("monica_verification_error").assertIsDisplayed()
            save(onNodeWithTag("monica_verification_dialog").captureToImage(), "verification-dialog-dark-error")
            runOnIdle { busy = true }
            onNodeWithTag("monica_verification_password").assertIsNotEnabled()
            onNodeWithTag("monica_verification_confirm").assertIsNotEnabled()
            onNodeWithTag("monica_verification_cancel").assertIsNotEnabled()
        }

    @Test fun actionConfirmationDialogRendersTargetAndTriggersCallbacksInLightAndOled() =
        runDesktopComposeUiTest(width = 640, height = 640) {
            var confirmed = 0
            var dismissed = 0
            var oled by mutableStateOf(false)
            setContent {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(if (oled) VaultThemeMode.DARK else VaultThemeMode.LIGHT, oledPureBlackEnabled = oled) {
                        MonicaActionConfirmationDialog(
                            title = "Move to Trash",
                            message = "Move Example Account to the trash?",
                            confirmLabel = "Move to Trash",
                            cancelLabel = "Cancel",
                            onConfirm = { confirmed++ },
                            onDismiss = { dismissed++ },
                            targetTitle = "Example Account",
                            targetMeta = "alice@example.invalid",
                            icon = MonicaIcons.Action.delete,
                            confirmIcon = MonicaIcons.Action.delete,
                            destructive = true,
                        )
                    }
                }
            }
            onNodeWithTag("monica_confirmation_dialog").assertIsDisplayed()
            save(onNodeWithTag("monica_confirmation_dialog").captureToImage(), "confirmation-dialog-light")
            onNodeWithTag("monica_verification_cancel").performClick()
            assertEquals(1, dismissed)
            runOnIdle { oled = true }
            waitForIdle()
            save(onNodeWithTag("monica_confirmation_dialog").captureToImage(), "confirmation-dialog-oled")
            onNodeWithTag("monica_verification_confirm").performClick()
            assertEquals(1, confirmed)
        }

    private fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }

    private fun save(bitmap: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels(bitmap), 0, bitmap.width)
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }
}
