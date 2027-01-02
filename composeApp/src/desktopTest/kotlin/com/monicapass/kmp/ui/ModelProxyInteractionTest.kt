package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.settings.ProxyDashboard
import java.nio.file.Files
import javax.swing.JPanel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ModelProxyInteractionTest {
    @Test fun selectSavedKeyOnceAndDistributeOnlyALocalCapability() {
        val binary = packagedProxyForTest()
        val dir = Files.createTempDirectory("proxy-center-model-ui-").toFile()
        val center = DesktopProxyManager(binary,dir.resolve("proxy")) { true }
        val source = dir.resolve("saved.mdbx"); val export = dir.resolve("client.json")
        val password = "Synthetic-Model-UI!"
        val upstream = "synthetic-model-key-837462"
        val session = testMdbxGateway(DesktopExchangeFileGateway(JPanel())).session(source.absolutePath)
        try {
            runBlocking {
                val initial = session.open(password,null,true,false)
                val revision = session.write(initial,MdbxChange.Folder(title="Test keys")).revision
                val folder = session.folders(expected=revision).items.single().id
                val payload = buildJsonObject {
                    put("schema","monica.api-token.v1"); put("provider","openai")
                    put("api_base","https://synthetic.example.invalid/v1"); put("token",upstream)
                }
                session.write(revision,MdbxChange.Entry(folder=folder,type="api-token",title="Writing assistant",payload=payload.toString(),
                    tokenMetadata=MdbxTokenMetadata(MdbxApiTokenMetadata.empty(),false)))
                session.lock()
            }
            runDesktopComposeUiTest(width=780,height=820) {
                setContent {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MonicaTheme(VaultThemeMode.DARK) { Surface { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                            ProxyDashboard(center,ProxyStore.MODELS) { suggested -> if (suggested == null) source else export }
                        } } }
                    }
                }
                fun awaitText(s: String) = waitUntil(timeoutMillis=55_000) { onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty() }
                awaitText("No client has access yet.")
                onNodeWithText("Choose MDBX file").performClick()
                onNodeWithTag("proxy-pwd").performTextInput(password)
                onNodeWithTag("proxy-submit").performClick()
                awaitText("Writing assistant")
                onNodeWithText("Choose an entry").assertIsDisplayed()
                onNodeWithText("OpenAI").performClick()
                onNodeWithText("Anthropic").performClick()
                onNodeWithText("Anthropic").performClick()
                onNodeWithText("OpenAI").performClick()
                onNodeWithTag("proxy-pwd").assertDoesNotExist()
                onNodeWithTag("proxy-name").performTextInput("writing-client")
                onNode(isDialog()).capturePageDesign("proxy-grant-form-dark")
                onNodeWithTag("proxy-submit").performClick()
                awaitText("Save proxy configuration")
                onNodeWithText("Save proxy configuration").performScrollTo().performClick()
                awaitText("Configuration saved")
                onRoot().capturePageDesign("proxy-active-grant-dark")
                val content = export.readText()
                assertFalse(content.contains(upstream) || content.contains(password))
                assertTrue(Json.parseToJsonElement(content).jsonObject.getValue("api_key").jsonPrimitive.content.startsWith("monica-"))
                onNodeWithContentDescription("Revoke grant").performScrollTo().performClick()
                onNodeWithTag("proxy-submit").performClick()
                awaitText("No client has access yet.")
            }
        } finally { center.invalidate(); session.lock(); dir.deleteRecursively() }
    }
}
