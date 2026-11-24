package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.platform.LocalAppResumed
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class KeePassHistoryInteractionTest {
    private val detail = NativeKeePassEntryDetail(NativeKeePassEntry("synthetic", "group", "Current", "", "", false, 3, true),
        emptyList(), emptyList(), emptyList(), null, "reviewed-revision", listOf(
            NativeKeePassHistoryVersion(0, "Earlier version", 1000, 4),
            NativeKeePassHistoryVersion(1, "Undated version", null, 3),
            NativeKeePassHistoryVersion(2, "Latest version", 2000, 5)))

    @Test fun fiveLanguagesLargeFontMousePreviewAndConfirmationKeepOriginalIndex() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            var preview: Int? = null
            val writes = mutableListOf<Triple<Int, String, Boolean>>()
            runDesktopComposeUiTest(width = 440, height = 760) {
                setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                            KeePassHistorySection(detail, null, false, true, { preview = it }) { index, revision, delete, done ->
                                writes += Triple(index, revision, delete); done()
                            }
                        }
                    } }
                } }
                val latestY = onNodeWithTag("kp-history-preview-2").fetchSemanticsNode().boundsInRoot.top
                val earlierY = onNodeWithTag("kp-history-preview-0").fetchSemanticsNode().boundsInRoot.top
                assertTrue(latestY < earlierY)
                onNodeWithTag("kp-history-preview-2").performScrollTo().performMouseInput { rightClick() }
                assertNull(preview)
                onNodeWithTag("kp-history-preview-2").performMouseInput { click() }
                assertEquals(2, preview)
                assertTrue(writes.isEmpty())
                if (language == VaultLanguage.CHINESE) save(onRoot().captureToImage(), "list-zh-large")
                onNodeWithTag("kp-history-restore-2").performScrollTo().performMouseInput { click() }
                onNodeWithTag("kp-history-confirm").assertIsDisplayed()
                save(onNode(isDialog()).captureToImage(), "restore-${language.name.lowercase()}-large")
                onNodeWithTag("kp-history-cancel").performMouseInput { click() }
                assertTrue(writes.isEmpty())
                onNodeWithTag("kp-history-delete-2").performScrollTo().performMouseInput { click() }
                onNodeWithTag("kp-history-confirm").performMouseInput { click() }
                onNodeWithTag("kp-history-confirm").assertDoesNotExist()
                assertEquals(listOf(Triple(2, "reviewed-revision", true)), writes)
            }
        }
    }

    @Test fun revisionReplacementAndBackgroundDismissReviewedActionsAndReadonlyDisablesWrites() {
        val current = mutableStateOf(detail)
        val resumed = mutableStateOf(true)
        val writable = mutableStateOf(true)
        var writes = 0
        runDesktopComposeUiTest(width = 700, height = 800) {
            setContent { CompositionLocalProvider(LocalAppResumed provides resumed.value) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                        KeePassHistorySection(current.value, null, false, writable.value, {}) { _, _, _, _ -> writes++ }
                    }
                } }
            } }
            onNodeWithTag("kp-history-restore-2").performScrollTo().performClick()
            onNodeWithTag("kp-history-confirm").assertExists()
            runOnIdle { current.value = detail.copy(sourceRevision = "new-revision") }
            onNodeWithTag("kp-history-confirm").assertDoesNotExist()
            onNodeWithTag("kp-history-delete-2").performScrollTo().performClick()
            runOnIdle { resumed.value = false }
            onNodeWithTag("kp-history-confirm").assertDoesNotExist()
            runOnIdle { resumed.value = true; writable.value = false }
            onNodeWithTag("kp-history-delete-2").assertIsNotEnabled()
            onNodeWithTag("kp-history-restore-2").assertIsNotEnabled()
            assertEquals(0, writes)
        }
    }

    private fun save(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap()
        val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x, y, pixels[x, y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "keepass-history-20261123").apply { mkdirs() }
        ImageIO.write(output, "png", File(directory, "$name.png"))
    }
}
