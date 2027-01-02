package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.capturePageDesign
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.settings.QuickSetupMigrationScreen
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

@OptIn(ExperimentalTestApi::class)
class SettingsOwnershipInteractionTest {
    private val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
    private val inDetail = hasAnyAncestor(hasTestTag("desktop_master_detail"))

    @Test fun unifiedPickerReviewsBeforeWritingAndCanCancelOrConfirm() {
        val gateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile {
                check(types.flatMap { it.extensions }.toSet() == setOf("json"))
                val json = """{"encrypted":false,"items":[{"id":"one","type":1,"name":"Synthetic","login":{"password":"synthetic-private"}},{"id":"two","type":2,"name":"Memo"}]}"""
                return ExchangeFile("demo.json", json.encodeToByteArray())
            }
            override suspend fun save(request: ExchangeSaveRequest): String? = null
        }
        withUi(gateway = gateway) { app, storage, _ ->
            runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
            waitForIdle()
            runOnIdle { app.openSettingsPage("IMPORT") }
            await(hasTestTag("transfer-choose-file"))
            capture("transfer-center-zh", "desktop_master_detail")
            onNodeWithTag("transfer-format").performClick()
            capture("import-formats-zh", "transfer-format-picker")
            onNodeWithTag("transfer-option-MONICA_ZIP").assertIsSelected()
            onNodeWithTag("transfer-option-BITWARDEN_JSON").performClick()
            val before = runBlocking { storage.read()!! }.copyOf()
            repeat(2) { attempt ->
                onNodeWithTag("transfer-choose-file").assertIsDisplayed().performClick()
                onNodeWithTag("transfer-continue").performClick()
                await(hasTestTag("transfer-review"))
                onNodeWithText("demo.json").assertIsDisplayed()
                onNodeWithText("synthetic-private", substring = true).assertDoesNotExist()
                assertContentEquals(before, runBlocking { storage.read() })
                if (attempt == 0) {
                    capture("transfer-review-zh", "transfer-review")
                    onNodeWithTag("transfer-cancel").performClick()
                    waitUntil { app.fileReview == null }
                    assertContentEquals(before, runBlocking { storage.read() })
                } else {
                    onNodeWithTag("transfer-confirm").performClick()
                    waitUntil { !app.exchangeBusy && app.entries.size == 1 && app.secureItems.size == 1 }
                    assertNotNull(app.entries.single().bitwardenVaultId)
                }
            }
        }
    }

    @Test fun androidPreviewExplainsRetainedFieldsAndBlocksIncompleteReplacement() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun record(path: String, id: Int, data: String) {
                zip.putNextEntry(ZipEntry(path))
                val row = """{"id":$id,"title":"Fixture","createdAt":10,"updatedAt":20,"itemData":${JsonPrimitive(data)}}"""
                zip.write(row.encodeToByteArray())
                zip.closeEntry()
            }
            record("bank_cards/item_1.json", 1,
                """{"cardNumber":"4111111111111111","cardholderName":"A","expiryMonth":"12","expiryYear":"2030","cardFace":{"layout":"Future"}}""")
            record("authenticators/totp_2.json", 2, """{"otpType":"YANDEX","secret":"JBSWY3DPEHPK3PXP","pin":"1234"}""")
        }
        val gateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>) = ExchangeFile("android.zip", bytes.toByteArray())
            override suspend fun save(request: ExchangeSaveRequest): String? = null
        }
        withUi(width = 560, fontScale = 1.5f, gateway = gateway) { app, storage, _ ->
            runOnIdle { app.openSettingsPage("IMPORT") }
            await(hasTestTag("transfer-choose-file"))
            val before = runBlocking { storage.read()!! }.copyOf()
            for (mode in listOf(PortableImportMode.REPLACE, PortableImportMode.MERGE)) {
                val label = if (mode == PortableImportMode.REPLACE) "Replace" else "Merge"
                onNodeWithText(label).performScrollTo().performClick()
                onNodeWithTag("transfer-choose-file").assertIsDisplayed().performClick()
                onNode(hasText("Continue") and hasAnyAncestor(isDialog())).performClick()
                await(hasTestTag("transfer-review"))
                for (warning in listOf(Res.string.transfer_card_face_unsupported, Res.string.transfer_verify_otp_mode)) {
                    onNodeWithText(runBlocking { getString(warning) }).performScrollTo().assertIsDisplayed()
                }
                onNodeWithText("JBSWY3DPEHPK3PXP", substring = true).assertDoesNotExist()
                val confirm = onNodeWithTag("transfer-confirm")
                if (mode == PortableImportMode.REPLACE) confirm.assertIsNotEnabled() else confirm.assertIsEnabled()
                onNodeWithTag("transfer-cancel").performClick()
                assertContentEquals(before, runBlocking { storage.read() })
            }
        }
    }

    @Test fun importModeAndAndroidDetailsDoNotStartAnExchange() = withUi(width = 560, fontScale = 1.5f) { app, storage, width ->
        runOnIdle { app.openSettingsPage("IMPORT") }
        await(hasTestTag("transfer-choose-file"))
        val before = runBlocking { storage.read()!! }.copyOf()
        val warning = runBlocking { getString(Res.string.local_settings_replace_warning) }
        val details = runBlocking { getString(Res.string.android_backup_detail) }
        onNodeWithText(warning).assertDoesNotExist()
        val action = onNodeWithTag("transfer-choose-file").assertIsDisplayed().getUnclippedBoundsInRoot()
        onNodeWithText("Replace").performScrollTo().performClick()
        onNodeWithText(warning).performScrollTo().assertIsDisplayed()
        assertEquals(action, onNodeWithTag("transfer-choose-file").assertIsDisplayed().getUnclippedBoundsInRoot())
        capture("import-replace-compact")
        onNodeWithText(details).performScrollTo().assertIsDisplayed()
        pickFormat("ONE_PASSWORD")
        onNodeWithText(details).assertDoesNotExist()
        onNodeWithText("Merge").assertDoesNotExist()
        runOnIdle { width.value = 1180 }
        pickFormat("MONICA_ZIP")
        onNodeWithText(warning).performScrollTo().assertIsDisplayed()
        onNodeWithText("Merge").performScrollTo().performClick()
        onNodeWithText(warning).assertDoesNotExist()
        assertFalse(app.exchangeBusy)
        assertContentEquals(before, runBlocking { storage.read() })
    }

    @Test fun bitwardenExportReviewsCountsAndRequiresConfirmation() {
        var saved: ByteArray? = null
        val gateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = null
            override suspend fun save(request: ExchangeSaveRequest): String {
                saved = request.bytes.copyOf()
                return request.suggestedName
            }
        }
        withUi(gateway = gateway) { app, _, _ ->
            runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
            waitForIdle()
            val otp = "JBSWY3DPEHPK3PXP"
            runOnIdle {
                app.saveEntry(null, PasswordEntryDraft(title = "Example", username = "demo",
                    password = "synthetic-secret", category = "Work", authenticatorKey = otp))
            }
            waitUntil(timeoutMillis = 15_000) { app.entries.size == 1 && !app.editorSaveBusy }
            runOnIdle { app.saveEntry(app.entries.single().id, "Example", "demo", "new-secret", "", "", "Work") }
            waitUntil(timeoutMillis = 15_000) { app.entries.single().password == "new-secret" && !app.editorSaveBusy }
            runOnIdle { app.openSettingsPage("EXPORT") }
            await(hasTestTag("transfer-export"))
            capture("export-center-zh", "desktop_master_detail")
            onNodeWithTag("transfer-format").performClick()
            onNodeWithTag("transfer-option-ZIP_BACKUP").assertIsSelected()
            capture("formats-zh", "transfer-format-picker")
            onNodeWithTag("transfer-option-EXPORT_BITWARDEN").performScrollTo().performClick()
            assertNull(saved)
            assertNull(app.bitwardenReview)
            repeat(2) { attempt ->
                onNodeWithTag("transfer-export").assertIsDisplayed().performClick()
                await(hasTestTag("bitwarden-review"))
                onNodeWithText("synthetic-secret", substring = true).assertDoesNotExist()
                onNodeWithText("new-secret", substring = true).assertDoesNotExist()
                onNodeWithText(otp, substring = true).assertDoesNotExist()
                onNodeWithText("导出 1 个登录项，跳过 0 项").assertIsDisplayed()
                val option = isToggleable() and hasAnyAncestor(hasTestTag("bitwarden-review"))
                val key = onNode(option and hasText("验证码密钥", substring = true)).assertIsOff()
                onNode(option and hasText("历史密码", substring = true)).assertIsOff().performClick()
                if (attempt == 0) {
                    key.performClick().assertIsOn()
                    capture("bitwarden-export-zh", "bitwarden-review")
                    onNodeWithTag("bitwarden-export-cancel").performClick()
                    waitUntil { app.bitwardenReview == null }
                    assertNull(saved)
                } else {
                    onNodeWithTag("bitwarden-export-confirm").performClick()
                    onNodeWithTag("transfer-master").performTextInput(MASTER)
                    onNodeWithTag("transfer-continue").performClick()
                    waitUntil(timeoutMillis = 15_000) { !app.exchangeBusy && saved != null }
                    val login = BitwardenJsonCodec.decode(checkNotNull(saved), 1, 2).data.entries.single()
                    assertEquals("", login.authenticatorKey)
                    assertEquals("synthetic-secret", login.passwordHistory.single().password)
                }
            }
        }
    }

    @Test fun androidExportFormatsAndZipProtectionAreSeparate() = withUi(width = 390, fontScale = 1.5f) { app, storage, _ ->
        runOnIdle { app.openSettingsPage("EXPORT") }
        await(hasTestTag("transfer-export"))
        val before = runBlocking { storage.read()!! }.copyOf()
        onNodeWithTag("transfer-format").performScrollTo().performClick()
        val expected = listOf("ZIP_BACKUP", "GOOGLE_OTP_QR", "TOTP_CSV", "EXPORT_KDBX", "STEAM_MAFILE", "EXPORT_BITWARDEN", "BITWARDEN_JSON_ENCRYPTED")
        assertEquals(expected, TransferFormat.exports.map { it.name })
        expected.forEach { onNodeWithTag("transfer-option-$it").performScrollTo().assertIsDisplayed() }
        onNodeWithTag("transfer-option-ZIP_BACKUP").performScrollTo().assertIsSelected().performClick()
        onNodeWithText("Encrypted V1").performScrollTo().performClick()
        onNodeWithTag("transfer-export").assertIsDisplayed().performClick()
        onNodeWithTag("transfer-continue").assertIsNotEnabled()
        onNodeWithText("Cancel").performClick()
        pickFormat("TOTP_CSV")
        onNodeWithTag("transfer-export").assertIsNotEnabled()
        onNodeWithText(runBlocking { getString(Res.string.otp_export_warning) }).performScrollTo().assertIsDisplayed()
        assertContentEquals(before, runBlocking { storage.read() })
    }

    @Test fun androidCsvSourcesHaveTheirOwnPageAndBackNavigation() = withUi { app, storage, _ ->
        runOnIdle { app.openSettingsPage("IMPORT") }
        await(hasTestTag("transfer-choose-file"))
        val before = runBlocking { storage.read()!! }.copyOf()
        val imports = listOf("BITWARDEN_JSON", "GOOGLE_QR", "ONE_PASSWORD", "MONICA_ZIP", "KDBX", "CSV_GROUP", "AEGIS", "STRATUM")
        val csv = listOf("MONICA_CSV", "KEEPASS_CSV", "BITWARDEN_CSV", "BITWARDEN_AUTHENTICATOR_CSV", "PROTON_PASS_CSV", "CHROME_CSV", "PASSWORD_KEYBOARD_CSV")
        assertEquals(imports, TransferFormat.imports.map { it.name })
        assertEquals(csv, TransferFormat.csv.map { it.name })
        pickFormat("CSV_GROUP")
        capture("csv-sources", "transfer-format-picker")
        csv.forEach { onNodeWithTag("transfer-option-$it").performScrollTo().assertIsDisplayed() }
        onNode(hasText("Back") and hasAnyAncestor(isDialog())).performClick()
        imports.forEach { onNodeWithTag("transfer-option-$it").performScrollTo().assertIsDisplayed() }
        onNodeWithTag("transfer-option-CSV_GROUP").performScrollTo().performClick()
        onNodeWithTag("transfer-option-CHROME_CSV").performScrollTo().performClick()
        onNodeWithTag("transfer-format").assertTextContains(runBlocking { getString(Res.string.import_type_csv_chrome_title) })
        assertFalse(app.exchangeBusy)
        assertContentEquals(before, runBlocking { storage.read() })
    }

    @Test fun desktopPasskeyHasOneDestinationAndKeepsMetadataDiagnostics() = withUi { app, _, _ ->
        val label = runBlocking { getString(Res.string.settings_page_passkey) }
        onNode(hasTestTag("settings-overview-search")).performTextInput(label)
        onNode(hasText(label) and hasClickAction() and !hasSetTextAction() and inList).assertDoesNotExist()

        runOnIdle { app.openSettingsPage("PASSKEY") }
        await(hasTestTag("passkey_page"))
        runOnIdle { assertEquals(VaultDestination.PASSKEY, app.currentDestination) }
        onNodeWithTag("passkey_more").performClick()
        onNodeWithTag("passkey_metadata_open").performClick()
        onNodeWithText("Key references").assertIsDisplayed()
        onNodeWithText("Password bindings").assertIsDisplayed()
        onNodeWithTag("passkey_metadata_close").performClick()
        onNodeWithTag("passkey_page").assertIsDisplayed()
    }

    @Test fun paletteEditorSavesOnlyTheSelectedSchemeAndCanCancelOrReset() = withUi { app, storage, width ->
        runOnIdle {
            app.updateThemeMode(VaultThemeMode.LIGHT)
            app.openSettingsPage("COLOR_SCHEME")
        }
        await(hasTestTag("palette_gallery"))
        val lilies = onNodeWithTag("palette_WATER_LILIES")
        lilies.performScrollTo().performClick().assertIsSelected()
        onNodeWithTag("palette_editor").assertDoesNotExist()
        capture("palette-gallery")
        lilies.performClick()
        onNodeWithTag("palette_style_VIVID").performClick()
        onNodeWithTag("palette_invert").performClick()
        onNodeWithTag("palette_contrast").performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
        onNodeWithTag("palette_primary").performClick()
        onNodeWithContentDescription("#E65100").performScrollTo().performClick()
        onNode(hasText("Save") and hasAnyAncestor(isDialog()) and !hasTestTag("palette_save")).performClick()
        assertEquals(PaletteTuning.Default, app.appearance.tuning)
        capture("palette-editor", "palette_editor")
        onNodeWithTag("palette_save").performClick()
        val expected = PaletteTuning(PaletteStyle.VIVID, 65, true, 0xFFE65100.toInt())
        waitUntil(timeoutMillis = 10_000) { runBlocking {
            val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
            try {
                cold.unlock(MASTER)
                cold.getUiPreferences().toAppearance().tuning == expected
            } finally { cold.close() }
        } }
        onNodeWithTag("palette_OCEAN_BLUE").performScrollTo().performClick().assertIsSelected()
        assertEquals(PaletteTuning.Default, app.appearance.tuning)
        runOnIdle {
            width.value = 420
            app.updateThemeMode(VaultThemeMode.DARK)
            app.updateLanguage(VaultLanguage.CHINESE)
        }
        lilies.performScrollTo().performClick().assertIsSelected()
        assertEquals(expected, app.appearance.tuning)
        capture("palette-compact-dark")
        lilies.performClick()
        onNodeWithTag("palette_reset").performClick()
        onNodeWithTag("palette_cancel").performClick()
        assertEquals(expected, app.appearance.tuning)
        lilies.performClick()
        onNodeWithTag("palette_invert").assertIsOn()
        onNodeWithTag("palette_reset").performClick()
        onNodeWithTag("palette_save").performClick()
        waitUntil { app.appearance.tuning == PaletteTuning.Default }
    }

    @Test fun colorPickerCancellationRestoresDraftAndOnlyApplyChangesTheme() = withUi { app, _, width ->
        val initial = app.customColorSeeds
        runOnIdle { app.openSettingsPage("CUSTOM_COLOR") }
        await(hasText("Ocean Blue"))
        onNodeWithText("Ocean Blue").performScrollTo().performClick().assertIsSelected()
        onNodeWithText("#1565C0").performScrollTo().performClick()
        onNodeWithContentDescription("#E65100").performScrollTo().performClick()
        onNodeWithText(runBlocking { getString(Res.string.attachment_move_dialog_cancel) }).performClick()
        onNodeWithText("#1565C0").assertIsDisplayed()
        onNodeWithText("Ocean Blue").assertIsSelected()
        assertEquals(initial, app.customColorSeeds)
        capture("custom-colors-wide")
        onNodeWithText("#1565C0").performClick()
        onNodeWithContentDescription("#E65100").performScrollTo().performClick()
        onNodeWithText(runBlocking { getString(Res.string.save) }).performClick()
        onNodeWithText("#E65100").assertIsDisplayed()
        assertEquals(initial, app.customColorSeeds)
        onNodeWithText("Apply Custom Colors").performScrollTo().performClick()
        waitUntil { app.customColorSeeds.primary == 0xFFE65100L }
        assertEquals(0xFF0277BDL, app.customColorSeeds.secondary)
        runOnIdle { width.value = 420 }
        onNodeWithText("Ocean Blue").performScrollTo().assertIsDisplayed()
        capture("custom-colors-compact")
        onNodeWithText("Apply Custom Colors").performScrollTo().assertIsDisplayed()
    }

    @Test fun scaleWheelDragKeepsDraftUntilMouseRelease() = withUi { app, _, _ ->
        openOverview("Interface scale")
        val slider = onNodeWithTag("interface-scale-slider")
        slider.performMouseInput { moveTo(center); press(); moveTo(Offset(width * .75f, center.y), delayMillis = 160) }
        runOnIdle { assertEquals(100, app.interfaceScalePercent) }
        val draft = slider.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].current.toInt()
        assertTrue(draft > 100)
        onNodeWithTag("interface-scale-value").assertTextEquals("$draft%")
        slider.performMouseInput { release() }
        waitUntil { app.interfaceScalePercent == draft }
        capture("scale-wheel-after-drag")
        onNodeWithTag("interface-scale-reset").performClick()
        waitUntil { app.interfaceScalePercent == 100 }
    }

    @Test fun interfaceScaleUsesSettingsDetailAndKeyboardChangesPersistWithoutAModal() = withUi { app, storage, _ ->
        runOnIdle { app.updateThemeMode(VaultThemeMode.LIGHT) }
        openOverview("Language")
        openOverview("Interface scale")
        onNode(hasTestTag("interface-scale-controls") and inDetail).assertIsDisplayed()
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
        onAllNodes(isDialog()).assertCountEquals(0)
        val slider = onNodeWithTag("interface-scale-slider")
        slider.performSemanticsAction(SemanticsActions.RequestFocus)
        slider.performKeyInput { pressKey(Key.DirectionRight) }
        waitUntil { app.interfaceScalePercent == 101 }
        onNodeWithTag("interface-scale-value").assertTextEquals("101%")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(110f) }
        waitUntil { app.interfaceScalePercent == 110 }
        waitUntil(timeoutMillis = 10_000) { runBlocking {
            val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
            try { cold.unlock(MASTER); cold.getUiPreferences().interfaceScalePercent == 110 }
            finally { cold.close() }
        } }
        assertTrue(app.settingsDetailVisible)
        capture("scale-inline-light")
        onNodeWithTag("interface-scale-reset").performClick().assertIsNotEnabled()
        assertEquals(100, app.interfaceScalePercent)
        onNode(hasContentDescription("Back") and inDetail).performClick()
        // Clicking a different item in the pinned index is a sibling selection, not a nested page.
        waitUntil { !app.settingsDetailVisible }
        onNodeWithTag("interface-scale-controls").assertDoesNotExist()
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        openOverview("Language")
        onNode(hasText("English") and inDetail).assertIsDisplayed()
    }

    @Test fun scaleSearchRouteRemainsInlineAcrossNarrowLayoutLargeTextAndLock() = withUi(fontScale = 1.5f) { app, _, width ->
        onNode(hasTestTag("settings-overview-search")).performTextInput("scale")
        openOverview("Interface scale")
        onNodeWithTag("interface-scale-slider").performSemanticsAction(SemanticsActions.SetProgress) { it(80f) }
        waitUntil { app.interfaceScalePercent == 80 }
        runOnIdle { width.value = 390 }
        capture("scale-after-narrow")
        onNodeWithTag("interface-scale-controls").assertExists()
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        onNodeWithTag("interface-scale-controls").assertExists()
        runOnIdle { app.updateThemeMode(VaultThemeMode.DARK) }
        onNodeWithTag("interface-scale-value").performScrollTo().assertTextEquals("80%")
        onNodeWithTag("interface-scale-reset").performScrollTo().assertIsDisplayed()
        onAllNodes(isDialog()).assertCountEquals(0)
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
        capture("scale-inline-compact-dark-zh")
        onNodeWithTag("interface-scale-reset").performClick()
        waitUntil { app.interfaceScalePercent == 100 }
        runOnIdle { width.value = 1180 }
        onNode(hasTestTag("interface-scale-controls") and inDetail).assertIsDisplayed()
        onNode(hasTestTag("settings-overview-search")).assertTextContains("scale")
        runOnIdle { app.lock() }
        onNodeWithTag("interface-scale-controls").assertDoesNotExist()
        assertFalse(app.settingsDetailVisible)
    }

    @Test fun masterPasswordPageOwnsLockControlsWithoutAnalysisOrCaptureDuplicates() = withUi { app, _, _ ->
        openOverview("Master Password & Locking")
        listOf("Reset Master Password", "Security Questions", "Auto Lock", "Clear clipboard").forEach {
            onNode(hasText(it) and hasClickAction() and inDetail).performScrollTo().assertIsDisplayed()
        }
        onNode(hasText("Screenshot Protection") and inDetail).assertDoesNotExist()
        onNode(hasText("Security Analysis") and inDetail).assertDoesNotExist()
        onAllNodes(hasContentDescription("Security Analysis") and hasAnyAncestor(hasTestTag("settings-overview-toolbar"))).assertCountEquals(1)
        onNode(hasText("Reset Master Password") and inDetail).performScrollTo()
        capture("security-en")
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        await(hasText("重设主密码") and inDetail)
        capture("security-zh")
    }

    @Test fun durationDialogsKeepLockAndClipboardChoicesSeparate() = withUi(fontScale = 1.5f) { app, _, _ ->
        openOverview("Master Password & Locking")
        fun choose(title: String, duration: String) {
            onNode(hasText(title) and hasClickAction() and inDetail).performScrollTo().performClick()
            onNode(hasText(duration) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
            onNode(isDialog()).assertDoesNotExist()
        }
        choose("Auto Lock", "1 minute")
        waitUntil(timeoutMillis = 10_000) { app.autoLockSeconds == 60 }
        choose("Clear clipboard", "20 seconds")
        waitUntil(timeoutMillis = 10_000) { app.clipboardClearSeconds == 20 }
        onNode(hasText("Clear clipboard") and hasClickAction() and inDetail).performScrollTo().performClick()
        onNode(hasText("20 seconds") and hasAnyAncestor(isDialog())).assertIsSelected()
        onNode(isDialog()).capturePageDesign("clipboard-duration-large")
        onNode(hasText("Never") and hasAnyAncestor(isDialog())).performClick()
        waitUntil(timeoutMillis = 10_000) { app.clipboardClearSeconds == 0 }
        assertEquals(60, app.autoLockSeconds)
    }

    @Test fun transferShortcutsReturnToHomeWithoutStartingAnExchange() = withUi { app, storage, _ ->
        val original = runBlocking { storage.read()!!.copyOf() }
        fun label(resource: org.jetbrains.compose.resources.StringResource) = runBlocking { getString(resource) }
        for ((action, destination) in listOf(
            Res.string.import_data to Res.string.local_settings_import_mode,
            Res.string.export_data to Res.string.transfer_zip_title,
        )) {
            onNode(hasText(label(action)) and hasClickAction() and inDetail).performScrollTo().performClick()
            onNode(hasText(label(destination)) and inDetail).performScrollTo().assertIsDisplayed()
            val directory = onNodeWithTag("settings-overview-toolbar").getUnclippedBoundsInRoot()
            val detail = onNodeWithTag("settings-detail-toolbar").getUnclippedBoundsInRoot()
            assertEquals(directory.top, detail.top)
            assertEquals(directory.bottom, detail.bottom)
            assertTrue(directory.right <= detail.left)
            onNode(hasContentDescription(label(Res.string.back)) and inDetail).performClick()
            onNode(hasText(label(Res.string.quick_actions_title)) and inDetail).assertExists()
            assertFalse(app.exchangeBusy)
            assertContentEquals(original, runBlocking { storage.read() })
        }
    }

    @Test fun directorySwitchChangesProtectionOnceAndOnePasswordSearchOpensImport() = withUi { app, _, _ ->
        val toggle = onNode(hasContentDescription("Screenshot Protection") and isToggleable() and inList)
        toggle.assertIsOn().performClick().assertIsOff()
        assertFalse(app.screenshotProtectionEnabled)
        toggle.performClick().assertIsOn()
        onNode(hasTestTag("settings-overview-search")).performTextInput("1password")
        onNode(hasTestTag("settings-overview-search")).performKeyInput { pressKey(Key.Enter) }
        await(hasTestTag("transfer-choose-file"))
        pickFormat("ONE_PASSWORD")
        onNodeWithTag("transfer-format").assertTextContains(runBlocking { getString(Res.string.onepassword_title) })
        onNodeWithText("LastPass", substring = true).assertDoesNotExist()
        assertTrue(app.screenshotProtectionEnabled)
    }

    @Test fun csvSourceSearchOpensTheFilePickerPageWithoutStartingImport() = withUi { app, storage, _ ->
        val original = runBlocking { storage.read()!!.copyOf() }
        for (query in listOf("Proton Pass", "Bitwarden CSV", "KeePass CSV")) {
            onNodeWithTag("settings-overview-search").performTextReplacement(query)
            onNode(hasText(query.removeSuffix(" CSV"), substring = true) and hasClickAction() and !hasSetTextAction() and inList).performScrollTo().performClick()
            await(hasTestTag("transfer-choose-file"))
            onNode(hasContentDescription("Back") and inDetail).performClick()
            waitForIdle()
        }
        assertFalse(app.exchangeBusy)
        assertContentEquals(original, runBlocking { storage.read() })
    }

    @Test fun screenshotSearchNavigatesWithoutWritingAndOnlyDetailTogglePersists() = withUi { app, storage, _ ->
        val original = runBlocking { storage.read()!!.copyOf() }
        onNode(hasTestTag("settings-overview-search")).performTextInput("screenshot")
        onAllNodes(hasText("Screenshot Protection") and hasClickAction() and inList).assertCountEquals(1)
        onNode(hasText("Master Password & Locking") and inList).assertDoesNotExist()
        onNode(hasText("Screenshot Protection") and inDetail).assertDoesNotExist()
        onAllNodes(isToggleable() and inList).assertCountEquals(0)
        onNode(hasText("Screenshot Protection") and hasClickAction() and inList).performClick()
        val toggle = onNode(hasText("Screenshot Protection") and isToggleable() and inDetail)
        toggle.assertIsOn()
        assertTrue(app.settingsDetailVisible)
        assertContentEquals(original, runBlocking { storage.read() })
        capture("capture-en")
        toggle.performClick().assertIsOff()
        waitUntil(timeoutMillis = 10_000) { !original.contentEquals(runBlocking { storage.read() }) }
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        try {
            runBlocking {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                assertFalse(cold.getUiPreferences().screenshotProtectionEnabled)
            }
        } finally { cold.close() }
        assertFalse(app.screenshotProtectionEnabled)
        assertTrue(app.settingsDetailVisible)
        onNode(hasTestTag("settings-overview-search")).assertTextContains("screenshot")
        // Clicking the visible switch area must use the same single row action.
        toggle.performTouchInput { click(Offset(width - 42f, height / 2f)) }.assertIsOn()
        assertTrue(app.screenshotProtectionEnabled)
        assertTrue(app.settingsDetailVisible)
        onNode(hasText("Enabled - Protecting sensitive information") and inDetail).assertIsDisplayed()
    }

    @Test fun capabilityPageAndAutofillHaveSeparateContentsAndRetainEveryUniqueCapability() = withUi { _, _, _ ->
        openOverview("Permissions")
        listOf("QR scanner", "SSH key generation", "Installed apps").forEach {
            onNode(hasText(it) and inDetail).performScrollTo().assertIsDisplayed()
        }
        listOf("Screenshot Protection", "Windows Hello", "Biometric Authentication", "Global fill", "Browser bridge").forEach {
            onNode(hasText(it) and inDetail).assertDoesNotExist()
        }
        onAllNodes(isToggleable() and inDetail).assertCountEquals(0)
        capture("capabilities-en")
        openOverview("Autofill")
        onNode(hasText("Global fill") and inDetail).assertIsDisplayed()
        onNode(hasText("Browser bridge") and inDetail).assertIsDisplayed()
        onNode(hasText("QR scanner") and inDetail).assertDoesNotExist()
    }

    @Test fun compactLargeTextCaptureRouteRetainsDetailAcrossResizeWithoutChangingProtection() = withUi(width = 390, fontScale = 1.5f) { app, storage, width ->
        val original = runBlocking { storage.read()!!.copyOf() }
        runOnIdle { app.openSettingsPage("SCREENSHOT_PROTECTION") }
        await(isToggleable() and inDetail)
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        onNode(isToggleable() and inDetail).assertIsDisplayed().assertIsOn()
        assertContentEquals(original, runBlocking { storage.read() })
        assertTrue(app.settingsDetailVisible)
        capture("capture-compact-large")
        onNode(isToggleable() and inDetail).performClick().assertIsOff()
        runOnIdle { width.value = 1180 }
        onNode(isToggleable() and inDetail).assertIsOff()
        onAllNodes(isToggleable() and inList).assertCountEquals(0)
        assertTrue(app.settingsDetailVisible)
        runOnIdle { width.value = 390; app.updateLanguage(VaultLanguage.CHINESE) }
        onNode(hasText("防截屏保护") and isToggleable() and inDetail).performScrollTo().assertIsDisplayed().assertIsOff()
        capture("capture-compact-large-zh")
    }

    @Test fun overviewAnalysisActionStillOpensAndReturnsToTheSelectedSecurityPage() = withUi { _, _, _ ->
        openOverview("Master Password & Locking")
        onNode(hasContentDescription("Security Analysis") and hasAnyAncestor(hasTestTag("settings-overview-toolbar"))).performClick()
        onNodeWithTag("security_analysis_back").assertIsDisplayed().performClick()
        onNode(hasText("Reset Master Password") and hasClickAction() and inDetail).assertIsDisplayed()
        onNode(hasText("Screenshot Protection") and inDetail).assertDoesNotExist()
    }

    @Test fun quickSetupRetainsCaptureProtectionAndAnAutofillRoute() = withUi(mobileWizard = true) { app, _, _ ->
        runOnIdle { app.openQuickSetup() }
        onNodeWithTag("setup-autofill").performScrollTo().assertIsDisplayed()
        val customize = runBlocking { getString(Res.string.kmp_ui_customize) }
        onNodeWithText(customize).performClick()
        repeat(3) { onNodeWithText("Next").performClick() }
        onNodeWithText("Step 5 of 7").assertIsDisplayed()
        val capture = onNode(hasText("Screenshot Protection") and isToggleable())
        capture.performScrollTo().assertIsDisplayed().assertIsOn()
        capture.performClick().assertIsOff()
        assertFalse(app.screenshotProtectionEnabled)
        onNodeWithText("Security questions").assertExists()
        onNodeWithText("QR scanner").assertExists()
        onNodeWithText("SSH key generation").assertExists()
        onNodeWithText("Installed apps").assertExists()
        onNodeWithText("Global fill").performScrollTo().assertIsDisplayed()
        onNodeWithText("Browser bridge").performScrollTo().assertIsDisplayed()
        onNodeWithText("Next").performClick()
        onNodeWithTag("transfer-choose-file").performScrollTo().assertIsDisplayed()
        pickFormat("KDBX")
        onNodeWithTag("transfer-choose-file").performScrollTo().assertIsDisplayed()
        onNodeWithText("Next").performClick()
        onNodeWithText("Step 7 of 7").assertIsDisplayed()
        assertFalse(app.exchangeBusy)
    }

    private fun ComposeUiTest.pickFormat(name: String) {
        onNodeWithTag("transfer-format").performScrollTo().performClick()
        onNodeWithTag("transfer-option-$name").performScrollTo().assertIsDisplayed().performClick()
    }

    private fun ComposeUiTest.openOverview(title: String) {
        onNode(hasText(title) and hasClickAction() and inList).performScrollTo().performClick()
    }

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, mobileWizard: Boolean = false,
        gateway: ExchangeFileGateway = UnavailableExchangeFileGateway,
        block: ComposeUiTest.(VaultAppState, MemoryVaultStorage, MutableState<Int>) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en", quickSetupCompleted = true,
                reduceAnimations = true, screenshotProtectionEnabled = true))
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                val size = mutableStateOf(width)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        Box(Modifier.width(size.value.dp).fillMaxHeight()) {
                            if (mobileWizard) {
                                val scope = rememberCoroutineScope()
                                val state = remember { VaultAppState(service, scope, System::currentTimeMillis) }
                                SideEffect { app = state }
                                LaunchedEffect(state) { state.initialize() }
                                MonicaResourceProvider(state.language) { MaterialTheme {
                                    if (state.isUnlocked) QuickSetupMigrationScreen(state)
                                } }
                            } else App(service, gateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                                desktopWorkspaceEnabled = true, onStateReady = { app = it })
                        }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true }
                if (!mobileWizard) {
                    runOnIdle { app!!.selectDestination(VaultDestination.SETTINGS) }
                    await(hasTestTag("settings-overview-search"))
                }
                block(app!!, storage, size)
            }
        } finally { service.close(); java.util.Locale.setDefault(locale) }
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.capture(name: String, tag: String = "workspace-status-host") {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag(tag).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(directory, "settings-$name.png")))
    }
    companion object { const val MASTER = "Synthetic-Settings-Ownership!" }
}
