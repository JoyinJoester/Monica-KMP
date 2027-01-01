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
import com.sun.jna.Platform
import com.monicapass.kmp.presentation.VaultAppState
import kotlinx.coroutines.runBlocking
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
                val manager=DesktopCliInstallation(f.payload,f.runtime,{true},mapOf((if (Platform.isWindows()) "Path" else "PATH") to old.path),f.activation,{ CliDiscoveryHints() })
                runDesktopComposeUiTest(width=900,height=800) {
                    setContent {
                        val state=app.rememberState()
                        val owner=remember {DesktopCommandOwner(f.runtime){state}}
                        CompositionLocalProvider(LocalCommandOwner provides owner) {
                            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                                MonicaTheme(com.monicapass.kmp.presentation.VaultThemeMode.LIGHT) {Surface {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                                    DesktopCliSetup(f.payload.resolve("monica-desktop-access"+f.suffix),manager)
                                }}}
                            }
                        }
                    }
                    waitUntil(timeoutMillis=15_000) {onAllNodesWithTag("cli-review-0").fetchSemanticsNodes().isNotEmpty()}
                    assertEquals(0,f.activation.calls)
                    onNodeWithTag("cli-review-0").performClick()
                    waitUntil(timeoutMillis=15_000) {onAllNodesWithTag("cli-migrate").fetchSemanticsNodes().isNotEmpty()}
                    onNodeWithTag("cli-migrate").assertIsNotEnabled()
                    onNodeWithTag("cli-migration-password-current").performTextInput("synthetic")
                    onNodeWithTag("cli-migrate").assertIsEnabled()
                    val output=File(System.getProperty("monica.kmp.uiEvidenceDir"),"cli-review.png").apply{parentFile.mkdirs()}
                    ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(),"png",output)
                    onNodeWithText("Cancel").performClick()
                    assertEquals(0,f.activation.calls)
                    onNodeWithTag("cli-refresh").assertDoesNotExist()
                    onNodeWithTag("cli-more").performClick()
                    onNodeWithTag("cli-refresh").assertIsDisplayed().performClick()
                    waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("cli-install") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithTag("cli-install").performClick()
                    waitUntil(timeoutMillis=30_000) {onAllNodesWithText("KMP command line installed").fetchSemanticsNodes().isNotEmpty()}
                    assertEquals(1,f.activation.calls)
                    f.programs.forEach {assertTrue(old.resolve(it).exists())}
                    ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",File(output.parentFile,"cli-installed.png"))
                }
            }
        }
    }

    @Test fun automaticDiscoveryThenOneMigrationActionRegistersVaultAndOptionallyRetiresOldCommands() {
        MigrationInteractionFixture().use { app ->
            DesktopCliInstallationTest.Fixture().use { f ->
                val old=f.root.resolve("custom-installed-cli").apply { mkdir() }
                f.programs.forEach { f.payload.resolve(it).copyTo(old.resolve(it)) }
                old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
                val config=old.resolve("data/gateway.json")
                f.command(f.payload.resolve("monica-pass"+f.suffix),listOf("-C",config.path,"init","--json","--secrets-stdin"),"""{"password":"synthetic"}""")
                val originalConfig=config.readBytes()
                val source=runBlocking { f.manager.preview(assertNotNull(f.manager.inspectDirectory(old))) }
                val originalDatabase=source.databases.single().path.readBytes()
                f.owner.close()
                runDesktopComposeUiTest(width=1000,height=900) {
                    lateinit var state: VaultAppState
                    lateinit var manager: DesktopCliInstallation
                    setContent {
                        state=app.rememberState()
                        LaunchedEffect(state.isInitialized) {
                            if(state.isInitialized) state.createVault("synthetic-desktop", "synthetic-desktop")
                        }
                        if(state.isUnlocked) {
                            val owner=remember { DesktopCommandOwner(f.runtime) { state }.also { it.start() } }
                            DisposableEffect(owner) { onDispose { owner.close() } }
                            manager=remember(owner) { DesktopCliInstallation(f.payload,f.runtime,owner.permission(),
                                mapOf((if (Platform.isWindows()) "Path" else "PATH") to old.path),f.activation,{ CliDiscoveryHints() }) }
                            CompositionLocalProvider(LocalCommandOwner provides owner) {
                                MonicaResourceProvider(VaultLanguage.CHINESE) {
                                    MonicaTheme(com.monicapass.kmp.presentation.VaultThemeMode.DARK, reduceAnimations=true) {
                                        Surface { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                                            DesktopCliSetup(f.payload.resolve("monica-desktop-access"+f.suffix),manager)
                                        } }
                                    }
                                }
                            }
                        }
                    }
                    waitUntil(timeoutMillis=30_000) { onAllNodesWithTag("cli-review-0").fetchSemanticsNodes().isNotEmpty() && !state.providers.busy }
                    assertEquals(0, f.activation.calls)
                    val images=File(System.getProperty("monica.kmp.uiEvidenceDir")).apply { mkdirs() }
                    ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",File(images,"cli-auto-found.png"))
                    onNodeWithTag("cli-review-0").performScrollTo().performClick()
                    waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("cli-migrate").fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithTag("cli-migration-password-current").performTextInput("wrong")
                    onNodeWithTag("cli-migrate").performClick()
                    waitUntil(timeoutMillis=30_000) { onAllNodesWithTag("cli-migration-error").fetchSemanticsNodes().isNotEmpty() }
                    assertEquals(0, f.activation.calls)
                    assertNull(manager.installed())
                    assertContentEquals(originalConfig,config.readBytes())
                    assertContentEquals(originalDatabase,source.databases.single().path.readBytes())
                    onNodeWithTag("cli-migration-password-current").performTextReplacement("synthetic")
                    onNodeWithTag("cli-migration-retire").performClick().assertIsOn()
                    ImageIO.write(onNode(isDialog()).captureToImage().toAwtImage(),"png",File(images,"cli-auto-migrate.png"))
                    onNodeWithTag("cli-migrate").performClick()
                    waitUntil(timeoutMillis=45_000) { onAllNodesWithTag("cli-setup-complete").fetchSemanticsNodes().isNotEmpty() }
                    val installed=assertNotNull(manager.installed())
                    onNodeWithTag("cli-register-imported").assertDoesNotExist()
                    assertEquals(1,f.activation.calls)
                    f.programs.forEach { assertFalse(old.resolve(it).exists()); assertTrue(installed.directory.resolve(it).isFile) }
                    val connections=runBlocking { app.service.getProviderConnections() }.localMdbx
                    assertEquals(1,connections.size)
                    assertTrue(File(connections.single().location).toPath().startsWith(installed.config.parentFile.toPath()))
                    assertContentEquals(originalConfig,config.readBytes())
                    assertContentEquals(originalDatabase,source.databases.single().path.readBytes())
                    ImageIO.write(onRoot().captureToImage().toAwtImage(),"png",File(images,"cli-auto-complete.png"))
                }
            }
        }
    }
}
