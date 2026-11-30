package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.settings.LanguageSelectionDialog
import com.monicapass.kmp.ui.settings.QuickSetupMigrationScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class LanguageSelectionInteractionTest {
    @Test fun switchingLanguageKeepsSavedProgressAndUpdatesDirectionAndStrings() = runDesktopComposeUiTest(width=900,height=650) {
        val language = mutableStateOf(VaultLanguage.ENGLISH)
        var direction: LayoutDirection? = null
        setContent { MonicaResourceProvider(language.value) { MaterialTheme {
            var step by rememberSaveable { mutableIntStateOf(1) }
            direction = LocalLayoutDirection.current
            Column {
                Text(stringResource(Res.string.qs_step_counter, step, 7))
                Button(onClick={step++}) { Text("advance-fixture") }
            }
        } } }
        onNodeWithText("advance-fixture").performClick()
        onNodeWithText("Step 2 of 7").assertExists()
        runOnIdle { language.value=VaultLanguage.ARABIC }
        waitForIdle()
        val arabic=runBlocking { getString(Res.string.qs_step_counter,2,7) }
        onNodeWithText(arabic).assertIsDisplayed()
        assertEquals(LayoutDirection.Rtl,direction)
        runOnIdle { language.value=VaultLanguage.CHINESE }
        onNodeWithText("第 2 步，共 7 步").assertIsDisplayed()
        assertEquals(LayoutDirection.Ltr,direction)
    }

    @Test fun everyLanguageCanBeSelectedWithLargeTextInAShortDialog() {
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
            runDesktopComposeUiTest(width=780,height=600) {
                var selected: VaultLanguage?=null
                setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1.5f)) {
                    MonicaResourceProvider(language) { MaterialTheme {
                        LanguageSelectionDialog(language,{ selected=it },{})
                    } }
                } }
                onNodeWithTag("language_options").performScrollToNode(hasTestTag("language_option_${language.name}"))
                onNodeWithTag("language_option_${language.name}").assertIsDisplayed()
                onNode(hasAnyAncestor(hasTestTag("language_option_${language.name}")) and isSelectable()).performClick()
                assertEquals(language,selected)
                if (language in listOf(VaultLanguage.CHINESE,VaultLanguage.ARABIC,VaultLanguage.PORTUGUESE_BRAZIL)) capture("picker-${language.name}")
            }
        }
    }

    @Test fun mobileQuickSetupChangesLanguageAndRendersPresetStepForEveryLocale() {
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
            val service=SecureVaultService(MemoryVaultStorage(),JvmVaultCrypto(defaultKdfIterations=10_000))
            runBlocking {
                assertEquals(VaultCreateResult.Success,service.create("Synthetic-Language-Only!"))
                service.saveUiPreferences(VaultUiPreferences(quickSetupCompleted=false,language="en"))
                service.lock()
            }
            try {
                runDesktopComposeUiTest(width=1180,height=800) {
                    var state:VaultAppState?=null
                    setContent {
                        val scope = rememberCoroutineScope()
                        val app = remember { VaultAppState(service, scope, { 1_000L }) }
                        SideEffect { state = app }
                        LaunchedEffect(app) { app.initialize() }
                        MonicaResourceProvider(app.language) { MaterialTheme {
                            if (app.isUnlocked && app.isQuickSetupVisible) QuickSetupMigrationScreen(app)
                        } }
                    }
                    waitUntil(timeoutMillis=15_000){state?.isInitialized==true}
                    runOnIdle { state!!.unlock("Synthetic-Language-Only!") }
                    waitUntil(timeoutMillis=15_000){state?.isUnlocked==true && state?.isQuickSetupVisible==true && state?.isBusy==false}
                    runOnIdle { state!!.updateLanguage(language) }
                    waitForIdle()
                    val start=runBlocking { getString(Res.string.kmp_ui_customize) }
                    onNodeWithText(start).assertIsDisplayed().performClick()
                    val title=runBlocking { getString(Res.string.qs_step_presets_title) }
                    onNodeWithText(title).assertIsDisplayed()
                    val counter=runBlocking { getString(Res.string.qs_step_counter,2,7) }
                    onNodeWithText(counter).assertIsDisplayed()
                    runOnIdle { state!!.updateLanguage(VaultLanguage.ENGLISH) }
                    waitForIdle()
                    onNodeWithText("Step 2 of 7").assertIsDisplayed()
                    runOnIdle { state!!.updateLanguage(language) }
                    waitForIdle()
                    onNodeWithText(counter).assertIsDisplayed()
                    if(language in listOf(VaultLanguage.CHINESE,VaultLanguage.TRADITIONAL_CHINESE_TAIWAN,VaultLanguage.ARABIC,VaultLanguage.PORTUGUESE_PORTUGAL))capture("setup-${language.name}")
                }
            } finally { service.close() }
        }
    }

    private fun ComposeUiTest.capture(name:String) {
        val root = if (name.startsWith("picker-")) onNode(isRoot() and hasAnyDescendant(hasTestTag("language_options"))) else onRoot()
        val bitmap=root.captureToImage();val pixels=IntArray(bitmap.width*bitmap.height);bitmap.readPixels(pixels)
        val image=BufferedImage(bitmap.width,bitmap.height,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,bitmap.width,bitmap.height,pixels,0,bitmap.width)
        val directory=File("docs/design/20261129-localization/compose").apply{mkdirs()}
        ImageIO.write(image,"png",File(directory,"$name.png"))
    }
}
