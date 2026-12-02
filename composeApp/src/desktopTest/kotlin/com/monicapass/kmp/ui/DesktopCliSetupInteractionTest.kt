package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toAwtImage
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.settings.DesktopCliSetup
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopCliSetupInteractionTest {
    @Test fun discoveryReviewCancelAndExplicitInstallUseTheNativePage() {
        MigrationInteractionFixture().use { app ->
            DesktopCliInstallationTest.Fixture().use { f ->
                val old=f.root.resolve("old").apply {mkdir()}
                f.programs.forEach {f.payload.resolve(it).copyTo(old.resolve(it))}
                old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
                f.command(f.payload.resolve("monica-pass"+f.suffix),listOf("-C",old.resolve("data/gateway.json").path,"init","--json","--secrets-stdin"),"""{"password":"synthetic"}""")
                val manager=DesktopCliInstallation(f.payload,f.runtime,{true},mapOf("PATH" to old.path),f.activation)
                runDesktopComposeUiTest(width=900,height=800) {
                    setContent {
                        val state=app.rememberState()
                        val owner=remember {DesktopCommandOwner(f.runtime){state}}
                        CompositionLocalProvider(LocalCommandOwner provides owner) {
                            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                                MaterialTheme {Surface {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                                    DesktopCliSetup(f.payload.resolve("monica-desktop-access"+f.suffix),manager)
                                }}}
                            }
                        }
                    }
                    waitUntil(timeoutMillis=15_000) {onAllNodesWithText("Review migration").fetchSemanticsNodes().isNotEmpty()}
                    assertEquals(0,f.activation.calls)
                    onNodeWithText("Review migration").performClick()
                    waitUntil(timeoutMillis=15_000) {onAllNodesWithTag("cli-migrate").fetchSemanticsNodes().isNotEmpty()}
                    onNodeWithTag("cli-migrate").assertIsNotEnabled()
                    onNodeWithTag("cli-migration-password-current").performTextInput("synthetic")
                    onNodeWithTag("cli-migrate").assertIsEnabled()
                    val output=File(System.getProperty("monica.kmp.uiEvidenceDir"),"cli-review.png").apply{parentFile.mkdirs()}
                    ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(),"png",output)
                    onNodeWithText("Cancel").performClick()
                    assertEquals(0,f.activation.calls)
                    onNodeWithTag("cli-install").performClick()
                    waitUntil(timeoutMillis=30_000) {onAllNodesWithText("KMP command line installed").fetchSemanticsNodes().isNotEmpty()}
                    assertEquals(1,f.activation.calls)
                    f.programs.forEach {assertTrue(old.resolve(it).exists())}
                    ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",File(output.parentFile,"cli-installed.png"))
                }
            }
        }
    }
}
