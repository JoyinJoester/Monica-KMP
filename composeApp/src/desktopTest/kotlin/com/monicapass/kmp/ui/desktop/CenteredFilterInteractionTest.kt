@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.components.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalLayoutApi::class)
class CenteredFilterInteractionTest {
    @Test fun windowCenterIsIndependentOfToolbarAndLayoutDirection() {
        for (direction in LayoutDirection.entries) {
            for (anchor in listOf(IntRect(8, 48, 80, 100), IntRect(900, 40, 970, 90))) {
                assertEquals(IntOffset(200, 150), DesktopFilterPosition.calculatePosition(anchor, IntSize(1000, 800), direction, IntSize(600, 500)))
                assertEquals(IntOffset(16, 16), DesktopFilterPosition.calculatePosition(anchor, IntSize(390, 520), direction, IntSize(358, 488)))
            }
        }
    }

    @Test fun centeredTilesAndDonePreserveSelectionsAndRestoreBackdrop() = panel(1180, 820, 1f, false)
    @Test fun smallRtlLargeTextKeepsTopSectionsAndActionsReachable() = panel(390, 620, 1.5f, true)

    private fun panel(width: Int, height: Int, fontScale: Float, rtl: Boolean) = runDesktopComposeUiTest(width = width, height = height) {
        var open by mutableStateOf(false)
        var favorite by mutableStateOf(false)
        var second by mutableStateOf(false)
        var surface = 0
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MonicaResourceProvider(if (rtl) VaultLanguage.ARABIC else VaultLanguage.CHINESE) {
                    MonicaTheme(VaultThemeMode.DARK, reduceAnimations = true) {
                        surface = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
                        ModalWorkspace { backdrop ->
                            Box(Modifier.fillMaxSize().then(backdrop).testTag("background")) {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawRect(Color.Blue)
                                    for (x in 0..120 step 8) drawRect(Color.White, Offset(x.toFloat(), 24f), Size(4f, 160f))
                                }
                                if (open) FilterMenuPanel(300.dp, "panel", listOf("databases", "folders", "quick"), false,
                                    "section-", "close", { open = false }) { _, _ ->
                                    FilterMenuList {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ExpressiveFilterChip(favorite, { favorite = !favorite }, { Text("收藏") }, Modifier.testTag("favorite"))
                                            ExpressiveFilterChip(second, { second = !second }, { Text("未分类") }, Modifier.testTag("second"))
                                        }
                                    }
                                    DesktopFilterTools(false, "new", "edit", "clear", {}, {}, { favorite = false; second = false }, { open = false })
                                }
                            }
                        }
                    }
                }
            }
        }
        val host = this as SkikoComposeUiTest
        val baseline = pixels(host.captureToImage())
        runOnIdle { open = true }
        val favoriteNode = onNodeWithTag("favorite")
        val secondNode = onNodeWithTag("second")
        val firstBounds = favoriteNode.getUnclippedBoundsInRoot()
        val secondBounds = secondNode.getUnclippedBoundsInRoot()
        val tabs = onNodeWithTag("panel-sections").getUnclippedBoundsInRoot()
        assertTrue(tabs.bottom <= firstBounds.top)
        if (!rtl) {
            assertEquals(firstBounds.top, secondBounds.top)
            assertTrue(firstBounds.right <= secondBounds.left)
        } else assertTrue(firstBounds.bottom <= secondBounds.top)
        favoriteNode.performMouseInput { click() }
        favoriteNode.assertIsOn().assertIsSelected()
        favoriteNode.requestFocus().performKeyInput { pressKey(Key.DirectionDown) }
        if (rtl) secondNode.assertIsFocused()
        onNodeWithTag("clear-done").assertIsDisplayed()
        val bitmap = host.captureToImage()
        val data = pixels(bitmap)
        val positions = data.indices.filter { data[it] == surface }
        assertTrue(positions.isNotEmpty())
        val minX = positions.minOf { it % bitmap.width }; val maxX = positions.maxOf { it % bitmap.width }
        val minY = positions.minOf { it / bitmap.width }; val maxY = positions.maxOf { it / bitmap.width }
        assertTrue(abs(minX + maxX + 1 - width) <= 2, "Panel pixels must be horizontally centered")
        assertTrue(abs(minY + maxY + 1 - height) <= 2, "Panel pixels must be vertically centered")
        assertTrue(minX >= 15 && minY >= 15)
        save(bitmap, if (rtl) "centered-small-rtl-large" else "centered-wide")
        onNodeWithTag("clear-done").performClick()
        onNodeWithTag("panel").assertDoesNotExist()
        assertTrue(favorite)
        assertContentEquals(baseline, pixels(host.captureToImage()), "Dismissal must release backdrop blur")
        runOnIdle { open = true }
        mainClock.autoAdvance = false
        runOnIdle { open = false }
        repeat(3) {
            mainClock.advanceTimeByFrame()
            assertContentEquals(baseline, pixels(host.captureToImage()), "Revoked filter content must leave no snapshot")
        }
        mainClock.autoAdvance = true
    }

    private fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }
    private fun save(image: ImageBitmap, name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        output.setRGB(0, 0, image.width, image.height, pixels(image), 0, image.width)
        check(ImageIO.write(output, "png", File(dir, "$name.png")))
    }
}
