package com.monicapass.kmp.ui.password

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.semantics.SemanticsActions
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.platform.AppLifecycleLock
import com.monicapass.kmp.platform.decodeBarcodeImage
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import com.monicapass.kmp.platform.keys.GpgKeyGenerator
import java.awt.image.BufferedImage
import java.io.File
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

/** Synthetic vaults and actual Compose actions. Raster checkpoints are not native OS captures. */
@OptIn(ExperimentalTestApi::class)
class MigrationPasswordInteractionTest {
    @Test fun unavailableLinkedNoteRemainsExplicitUntilUnlinkedAndCanBeLinkedAgain() = withPasswordUi("linked-note-state", seed = {
        upsert(VaultEntry("linked-login", "Synthetic linked login", "user", "synthetic", boundNoteId = "missing"))
        saveSecureItem(VaultSecureItem("available-note", VaultSecureItemType.NOTE, "Synthetic related note",
            note = VaultNoteData("Synthetic linked body")), 1L)
    }) { fixture ->
        openPasswordListRow("Synthetic linked login")
        val unavailable = "The linked note is unavailable. You can relink or remove this reference."
        onNodeWithTag("password_detail_list").performScrollToNode(hasText(unavailable))
        onNodeWithText(unavailable).assertIsDisplayed()
        assertEquals("missing", fixture.coldEntries().single().boundNoteId)
        onNodeWithText("Unlink").performClick()
        // Wait for the UI to publish the commit before opening the same file from a second service.
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("Unlink")).fetchSemanticsNodes().isEmpty() }
        assertNull(fixture.coldEntries().single().boundNoteId)
        onNodeWithText("Link Note").performClick()
        onNodeWithText("Synthetic related note").performClick()
        await(hasText("Unlink"))
        assertEquals("available-note", fixture.coldEntries().single().boundNoteId)
        onNodeWithTag("password_detail_list").performScrollToNode(hasText("Synthetic linked body"))
        onNodeWithText("Synthetic linked body").assertIsDisplayed()
    }

    @Test fun blankTitleSaveRefocusesTheFieldAndKeepsTheDraft() = withPasswordUi("required-title") { fixture ->
        onNodeWithContentDescription("Add Password").performClick()
        await(hasText("Title *") and hasSetTextAction())
        editorList().performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_editor_save").performClick()
        await(hasText("Title is required"))
        field("Title *").assertIsFocused()
        assertTrue(fixture.coldEntries().isEmpty())
        field("Title *").performTextInput("Corrected title")
        onNodeWithText("Title is required").assertDoesNotExist()
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Add Password"))
        assertEquals("Corrected title", fixture.coldEntries().single().title)
    }

    @Test
    fun supportedSshEditingPreservesUnknownStructuredMetadataAndColdReopens() {
        val generated = runBlocking { com.monicapass.kmp.platform.keys.generatePasswordSshKey("ED25519", 256, "before") }
        val raw = JsonObject(generated.mapValues { (key, value) -> if (key == "keySize") JsonPrimitive(value.toInt()) else JsonPrimitive(value) } +
            mapOf("schema" to JsonPrimitive("monica.ssh-key.v1"), "vendor" to Json.parseToJsonElement("""{"integer":9007199254740993,"flags":[true,null]}"""), "futureEnabled" to JsonPrimitive(true))).toString()
        val original = VaultEntry(id = "supported-ssh", title = "Supported SSH", username = "",
            password = "retained-login-password", loginType = VaultEntry.LOGIN_TYPE_SSH_KEY, sshKeyData = raw)
        withPasswordUi("supported-ssh-metadata", seed = { upsert(original) }) { fixture ->
            openPasswordListRow(original.title)
            await(hasContentDescription("Edit"))
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Identity / comment").performTextReplacement("after")
            capture(fixture, "shared-ssh-form")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            val expected = Json.parseToJsonElement(raw).jsonObject + ("comment" to JsonPrimitive("after"))
            assertEquals(JsonObject(expected), Json.parseToJsonElement(saved.sshKeyData))
            assertEquals(original.password, saved.password)
            assertEquals(original.id, saved.id)
        }
    }

    @Test
    fun futureSshFieldsRemainReadOnlyAndRenamePreservesTheirExactBytes() {
        val raw = """ {"schema":"monica.ssh-key.v2","publicKeyOpenSsh":{"ref":"future-material"},"keySize":256,"vendor":{"integer":9007199254740993}} """
        val original = VaultEntry(id = "future-ssh", title = "Future SSH", username = "", password = "retained-login-password",
            loginType = VaultEntry.LOGIN_TYPE_SSH_KEY, sshKeyData = raw)
        withPasswordUi("future-ssh", seed = { upsert(original) }) { fixture ->
            openPasswordListRow(original.title)
            await(hasContentDescription("Edit"))
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            onAllNodes(hasText("Public key") and hasSetTextAction()).assertCountEquals(0)
            onAllNodes(hasText("Private key") and hasSetTextAction()).assertCountEquals(0)
            onAllNodesWithText("Generate").assertCountEquals(0)
            field("Title *").performTextReplacement("Renamed future SSH")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            assertEquals(original.id, saved.id)
            assertEquals(raw, saved.sshKeyData)
            assertEquals(original.password, saved.password)
            assertEquals("Renamed future SSH", saved.title)
            capture(fixture, "retained-future-format")
        }
    }

    @Test
    fun standaloneApiKeyUsesTheTypeMenuAndRetainsUnknownFieldsAcrossEditingAndColdOpen() {
        val extra = VaultCustomField("vendor-field", "vendor-extension", "retain-exactly", true)
        val original = PasswordTemplateCodec.withApiUrl(PasswordEntryDraft(title = "API account", password = "synthetic-api-key",
            customFields = listOf(extra)), "https://api.example.invalid/").toEntry(null, 100) { "api-account" }
        withPasswordUi("standalone-api", seed = { upsert(original) }) { fixture ->
            openPasswordListRow(original.title)
            await(hasContentDescription("Edit"))
            assertDetailField(fixture, "Key", original.password, hidden = true)
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("API endpoint").performTextReplacement("https://api.example.invalid/v2/")
            scrollToField("Environment").performTextInput("staging")
            scrollToField("Scopes").performTextInput("read:issues, write:labels")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            assertEquals(original.id, saved.id)
            assertEquals(PasswordTemplateCodec.API_KEY, PasswordTemplateCodec.type(PasswordEntryDraft.fromEntry(saved)))
            assertEquals("https://api.example.invalid/v2/", PasswordTemplateCodec.apiUrl(PasswordEntryDraft.fromEntry(saved)))
            val fields = PasswordTemplateCodec.apiFields(PasswordEntryDraft.fromEntry(saved))
            assertEquals("staging", fields["environment"])
            assertEquals("read:issues, write:labels", fields["scopes"])
            assertEquals(extra, saved.customFields.single { it.id == extra.id })
            assertEquals(original.password, saved.password)
            capture(fixture, "api-key-detail")
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Key").performTextReplacement("discard-this-key")
            onNodeWithContentDescription("Back").performClick()
            await(hasContentDescription("Edit"))
            assertEquals(saved, fixture.coldEntries().single())
        }
    }

    @Test
    fun standaloneSshGenerationSavesARealKeyAndExportsTheSamePrivateMaterial() {
        val exports = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        val files = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = error("No import expected")
            override suspend fun save(request: ExchangeSaveRequest): String {
                exports += request.suggestedName to request.bytes.decodeToString()
                return "synthetic-output"
            }
        }
        withPasswordUi("standalone-ssh", fileGateway = files) { fixture ->
            startEntry("SSH development")
            onNodeWithContentDescription("Login Type").performClick()
            onNode(hasText("SSH key") and hasClickAction()).performClick()
            await(hasText("Algorithm") and hasSetTextAction())
            scrollToField("Identity / comment").performTextInput("synthetic@example.invalid")
            onNodeWithText("Generate").performScrollTo().performClick()
            waitUntil(timeoutMillis = 30_000) { field("Public key").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.startsWith("ssh-ed25519 ") }
            assertTrue(fixture.coldEntries().isEmpty())
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            assertEquals(VaultEntry.LOGIN_TYPE_SSH_KEY, saved.loginType)
            val key = Json.parseToJsonElement(saved.sshKeyData).jsonObject
            val public = key.getValue("publicKeyOpenSsh").jsonPrimitive.content
            val private = key.getValue("privateKeyOpenSsh").jsonPrimitive.content
            assertTrue(public.endsWith(" synthetic@example.invalid"))
            assertTrue(private.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
            assertTrue(key.getValue("fingerprintSha256").jsonPrimitive.content.startsWith("SHA256:"))
            onNodeWithTag("password_detail_list").performScrollToIndex(0)
            onNodeWithTag("ssh_fingerprint_panel").assertIsDisplayed()
            val grid = onNodeWithTag("ssh_fingerprint_art").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val digest = onNodeWithTag("password_detail_field_Fingerprint").fetchSemanticsNode().boundsInRoot
            assertTrue(digest.right <= grid.left, "The desktop detail should show the fingerprint alongside its diagram")
            capture(fixture, "ssh-detail")
            assertDetailField(fixture, "Private key", private, hidden = true)
            onAllNodesWithText("Export to file").assertCountEquals(2)
            onAllNodesWithText("Export to file")[1].performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { exports.size == 1 }
            assertEquals("private-key.txt" to private, exports.single())
            assertEquals(saved, fixture.coldEntries().single())
            assertDetailField(fixture, "Fingerprint", key.getValue("fingerprintSha256").jsonPrimitive.content)
        }
    }

    @Test
    fun standaloneGpgImportsOneRealRingAndColdReopensItsPrivateKeyAndCertificate() {
        val source = GpgKeyGenerator.generate("Synthetic PC", "pc@example.invalid", 3072, 0)
        val picker = ScriptedPicker().apply { enqueue("synthetic.asc", source.privateKey.encodeToByteArray()) }
        withPasswordUi("standalone-gpg", fileGateway = picker) { fixture ->
            startEntry("GPG development")
            onNodeWithContentDescription("Login Type").performClick()
            onNode(hasText("GPG key") and hasClickAction()).performClick()
            await(hasText("Public key") and hasSetTextAction())
            onNodeWithText("Import key").performScrollTo().performClick()
            waitUntil(timeoutMillis = 30_000) { field("Fingerprint").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == source.fingerprint }
            assertTrue(fixture.coldEntries().isEmpty())
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            val fields = PasswordTemplateCodec.gpgFields(PasswordEntryDraft.fromEntry(saved))
            assertEquals(source.publicKey, fields["publicKey"])
            assertEquals(source.privateKey, fields["privateKey"])
            assertEquals(source.fingerprint, fields["fingerprint"])
            assertEquals(source.userId, fields["userId"])
            assertDetailField(fixture, "Private key", source.privateKey, hidden = true)
            capture(fixture, "gpg-detail")
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Fingerprint").assertTextContains(source.fingerprint)
            onNodeWithContentDescription("Back").performClick()
            await(hasContentDescription("Edit"))
            assertEquals(saved, fixture.coldEntries().single())
        }
    }

    @Test
    fun identicalUrlsKeepSeparateRulesAcrossMoveSaveAndReopen() = withPasswordUi("url-rules") { fixture ->
        val url = "https://login.example.invalid/account"
        startEntry("Synthetic URL rules")
        onNodeWithTag("url_row_0").performTextInput(url)
        onNodeWithTag("url_match_action_0").performClick()
        onNodeWithTag("url_match_EXACT").performClick()
        capture(fixture, "dialog")
        onNodeWithTag("url_match_confirm").performClick()
        onNodeWithTag("url_add").performClick()
        onNodeWithTag("url_row_1").performTextInput(url)
        onNodeWithTag("url_match_action_1").performClick()
        onNodeWithTag("url_match_NEVER").performScrollTo().performClick()
        onNodeWithTag("url_match_confirm").performClick()
        onNodeWithTag("url_actions_1").performClick()
        onNodeWithText("Move Up").performClick()
        onNodeWithTag("url_mode_0", useUnmergedTree = true).assertTextContains("Never")
        onNodeWithTag("url_mode_1", useUnmergedTree = true).assertTextContains("Exact Match")
        capture(fixture, "editor")
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Edit"))
        val saved = fixture.coldEntries().single()
        assertEquals(listOf(PasswordUrlRules.Mode.NEVER, PasswordUrlRules.Mode.EXACT),
            PasswordUrlRules.read(saved.customFields)?.map { it.mode })
        await(hasText("Exact Match"))
        capture(fixture, "detail")
        onNodeWithContentDescription("Edit").performClick()
        await(hasTestTag("url_row_1"))
        onNodeWithTag("url_row_1").performTextReplacement("(?=invalid)")
        onNodeWithTag("url_match_action_1").performClick()
        onNodeWithTag("url_match_REGEX").performScrollTo().performClick()
        onNodeWithTag("url_match_confirm").assertIsNotEnabled()
        onNodeWithTag("url_match_cancel").performClick()
        onNodeWithTag("url_mode_1", useUnmergedTree = true).assertTextContains("Exact Match")
        assertEquals(saved, fixture.coldEntries().single())
    }

    @Test
    fun urlMenuAndShortCredentialNoteSurviveSecondPasswordSaveAndColdReopen() = withPasswordUi("project") { fixture ->
        startEntry("Two-password project")
        onNodeWithTag("url_row_0").performTextInput("https://first.example.invalid")
        onNodeWithText("Add URL").performClick()
        onNodeWithTag("url_row_1").performTextInput("https://second.example.invalid")
        onNodeWithTag("url_actions_1").performClick()
        onNodeWithText("Move Up").performClick()
        onNodeWithTag("url_row_0").assertTextContains("https://second.example.invalid")
        onNodeWithTag("url_actions_1").performClick()
        onNodeWithText("Delete").performClick()
        field("Username").performScrollTo().performTextInput("project@example.invalid")
        field("Password").performScrollTo().performTextInput("First-Synthetic-Secret!")
        field("Note").performScrollTo().performTextInput("Short note belongs to this credential")
        onNodeWithText("Add password").performScrollTo().performClick()
        scrollToField("Password 2").performTextInput("Second-Synthetic-Secret!")
        capture(fixture, "two-password-draft")
        onNodeWithTag("password_editor_save").assertIsDisplayed().performClick()
        await(hasContentDescription("Edit"))
        val rows = fixture.coldEntries()
        assertEquals(2, rows.size)
        assertEquals(setOf("First-Synthetic-Secret!", "Second-Synthetic-Secret!"), rows.map { it.password }.toSet())
        assertEquals(1, rows.map { it.passwordGroupId }.distinct().size)
        assertTrue(rows.all { it.passwordGroupId != null && it.username == "project@example.invalid" })
        assertTrue(rows.all { it.website == "https://second.example.invalid" && it.websites.isEmpty() })
        assertTrue(rows.all { it.notes.isEmpty() }, "Credential note must not be flattened into the separate long-note field")
        val restored = ProjectCredentialGroup.restore(rows, rows.associate { it.id to it.customFields })
        assertEquals("Short note belongs to this credential", restored.single().note)
        onNodeWithContentDescription("Edit").performClick()
        await(hasText("Edit Password"))
        scrollToField("Password 2").assertTextContains("Second-Synthetic-Secret!")
        onNodeWithTag("credential_note_${restored.single().id}").performScrollTo().assertTextContains("Short note belongs to this credential")
        capture(fixture, "reopened-project")
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Edit"))
        assertEquals(rows, fixture.coldEntries())
    }

    @Test
    fun savedEmbeddedTokenIsDiscardedWhenParentPasswordEditorIsCancelled() = withPasswordUi("cancel-block") { fixture ->
        val before = fixture.file.readBytes()
        startEntry("Cancelled parent")
        openBlock(PasswordContentBlocks.Kind.API_TOKEN)
        onNodeWithTag("block_title").performTextInput("Unsaved token block")
        onNodeWithTag("block_field_provider").performTextInput("github")
        onNodeWithTag("block_field_token").performTextInput("discarded-synthetic-token")
        onNodeWithTag("block_save").performClick()
        await(hasTestTag("password_editor_save"))
        onNodeWithTag("content_block_editor").assertDoesNotExist()
        assertTrue(fixture.coldEntries().isEmpty(), "Block Save changes only the parent draft")
        assertContentEquals(before, fixture.file.readBytes())
        capture(fixture, "parent-with-token-draft")
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Add Password"))
        assertTrue(fixture.coldEntries().isEmpty())
        assertContentEquals(before, fixture.file.readBytes())
        onNodeWithText("Cancelled parent").assertDoesNotExist()
    }

    @Test fun failedEnvironmentSaveKeepsDraftAvailableForCorrection() = runDesktopComposeUiTest {
        val original = PasswordContentBlocks.create(PasswordContentBlocks.Kind.ENV_FILE)
            .edited("Synthetic", mapOf("envText" to "KEY=test"))
        var attempts = 0
        var saved: PasswordContentBlocks.Block? = null
        setContent {
            PasswordContentBlockEditor(PasswordContentBlocks.Stored(PasswordContentBlocks.token(original.id), original),
                onChange = {
                    attempts++
                    require(attempts > 1)
                    saved = it
                }, onDelete = {}, initiallyOpen = true, showCard = false)
        }
        onNodeWithTag("block_title").performTextReplacement("Edited")
        onNodeWithTag("block_save").performClick()
        waitForIdle()
        assertEquals(1, attempts)
        onNodeWithTag("block_title").assertTextContains("Edited")
        onNodeWithTag("block_save").performClick()
        waitForIdle()
        assertEquals("Edited", saved?.title)
        assertEquals("KEY=test", saved?.value("envText"))
    }

    @Test fun environmentImportRequiresParentSaveAndExportsExactTextFromMaskedDetail() {
        val text = "# local only\r\n\r\nEXAMPLE=\"a=b\"\r\nREGION=東京\r\n" + "# test\r\n".repeat(230)
        val bytes = text.encodeToByteArray()
        val export = CompletableDeferred<Pair<String, String>>()
        val files = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile {
                assertTrue("env" in types.single().extensions)
                return ExchangeFile(".env", bytes)
            }
            override suspend fun save(request: ExchangeSaveRequest): String {
                export.complete(request.suggestedName to request.bytes.decodeToString())
                return request.suggestedName
            }
        }
        withPasswordUi("environment", fileGateway = files) { fixture ->
            startEntry("Development")
            openBlock(PasswordContentBlocks.Kind.ENV_FILE)
            onNodeWithTag("block_save").performClick()
            await(hasText("Required"))
            onNodeWithTag("block_title").performTextInput("Project settings")
            onNodeWithTag("block_field_environment").performTextInput("staging")
            onNodeWithContentDescription("Import from file").performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { bytes.all { it == 0.toByte() } }
            waitForIdle()
            capture(fixture, "editor")
            onNodeWithTag("block_save").performClick()
            await(hasTestTag("password_editor_save"))
            assertTrue(fixture.coldEntries().isEmpty())
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val entry = fixture.coldEntries().single()
            val block = assertNotNull(PasswordContentBlocks.read(entry.customFields).single().block)
            assertEquals("staging", block.value("environment"))
            assertEquals(text, block.value("envText"))
            assertTrue(entry.customFields.filter { PasswordContentBlocks.owns(it.title) }.all { it.isProtected })
            onNodeWithTag("password_detail_list").performScrollToNode(hasText("Project settings"))
            onNodeWithText("Project settings").performClick()
            val parent = hasTestTag("password_detail_field_.env contents")
            await(parent)
            onNode(hasTestTag("sensitive_field_value") and hasAnyAncestor(parent)).assertTextEquals("••••••••")
            capture(fixture, "masked")
            onNodeWithText("Export plaintext .env").performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { export.isCompleted }
            assertEquals("project.env" to text, runBlocking { export.await() })
        }
    }

    @Test
    fun apiKeyRequiresValueThenPersistsOnlyWithParentSaveAndReopensUnchanged() = withPasswordUi("save-block") { fixture ->
        startEntry("API project")
        openBlock(PasswordContentBlocks.Kind.API_KEY)
        onNodeWithTag("block_title").performTextInput("Local endpoint credential")
        onNodeWithTag("block_save").performClick()
        await(hasText("Required"))
        onNodeWithTag("content_block_editor").assertExists()
        assertTrue(fixture.coldEntries().isEmpty())
        onNodeWithTag("block_field_key").performTextInput("synthetic-api-secret")
        onNodeWithTag("block_field_url").performTextInput("local-placeholder")
        onNodeWithTag("block_save").performClick()
        await(hasTestTag("password_editor_save"))
        onNodeWithTag("content_block_editor").assertDoesNotExist()
        assertTrue(fixture.coldEntries().isEmpty())
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Edit"))
        val saved = fixture.coldEntries().single()
        val block = assertNotNull(PasswordContentBlocks.read(saved.customFields).single().block)
        assertEquals(PasswordContentBlocks.Kind.API_KEY, block.kind)
        assertEquals("Local endpoint credential", block.title)
        assertEquals("synthetic-api-secret", block.value("key"))
        assertEquals("local-placeholder", block.value("url"))
        onNodeWithContentDescription("Edit").performClick()
        await(hasText("Edit Password"))
        val token = PasswordContentBlocks.token(block.id)
        editorList().performScrollToNode(hasTestTag("block_card_$token"))
        onNodeWithTag("block_card_$token").performClick()
        await(hasTestTag("content_block_editor"))
        onNodeWithTag("block_field_key").assertTextContains("synthetic-api-secret")
        onNodeWithTag("block_field_url").assertTextContains("local-placeholder")
        capture(fixture, "reopened-api-key")
        onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("content_block_editor"))).performClick()
        await(hasTestTag("password_editor_save"))
        onNodeWithTag("content_block_editor").assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Edit"))
        assertEquals(saved, fixture.coldEntries().single())
    }

    @Test
    fun legacyFalsePreferenceStillUsesContentEditorAndNotesOnlyPersistWithParentSave() = withPasswordUi("legacy-notes") { fixture ->
        val before = fixture.file.readBytes()
        startEntry("Cancelled note parent")
        onNodeWithTag("password_content_editor").assertExists()
        onNodeWithTag("password_classic_editor").assertDoesNotExist()
        openNotes()
        field("Notes").performTextInput("Discard this long note")
        onNodeWithTag("content_detail_back").performClick()
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Add Password"))
        assertTrue(fixture.coldEntries().isEmpty())
        assertContentEquals(before, fixture.file.readBytes())

        startEntry("Saved note parent")
        openNotes()
        field("Notes").performTextInput("Keep this separate long note")
        onNodeWithText("Confirm").performClick()
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Edit"))
        val saved = fixture.coldEntries().single()
        assertEquals("Keep this separate long note", saved.notes)
        assertNull(ProjectCredentialGroup.read(saved.customFields))
        onNodeWithContentDescription("Edit").performClick()
        await(hasTestTag("password_content_editor"))
        editorList().performScrollToNode(hasTestTag("content_panel_NOTES"))
        onNodeWithTag("content_panel_NOTES").performClick()
        await(hasTestTag("content_detail_NOTES"))
        field("Notes").assertTextContains(saved.notes)
        capture(fixture, "reopened-long-note")
        onNodeWithTag("content_detail_back").performClick()
        onNodeWithContentDescription("Back").performClick()
        assertEquals(saved, fixture.coldEntries().single())
    }

    @Test
    fun barcodeUsesItsOwnEditorBranchAndColdReopensWithoutPasswordContentControls() = withPasswordUi("barcode") { fixture ->
        startEntry("Synthetic QR item")
        onNodeWithContentDescription("Login Type").performClick()
        onNodeWithText("QR Code").performClick()
        await(hasTestTag("password_classic_editor"))
        onNodeWithTag("password_content_editor").assertDoesNotExist()
        onNodeWithTag("password_content_add").assertDoesNotExist()
        field("Code content").performScrollTo().performTextInput("Local-only QR content")
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Edit"))
        val saved = fixture.coldEntries().single()
        assertEquals(VaultEntry.LOGIN_TYPE_BARCODE, saved.loginType)
        assertEquals("Local-only QR content", saved.barcodePayload)
        assertTrue(saved.password.isEmpty())
        await(hasTestTag("password_barcode_preview_QR_CODE"))
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_barcode_preview_QR_CODE"))
        assertEquals(saved.barcodePayload, decodedPreview("password_barcode_preview_QR_CODE"))
        assertDetailField(fixture, "Code content", saved.barcodePayload)
        onNodeWithContentDescription("Edit").performClick()
        await(hasTestTag("password_classic_editor"))
        field("Code content").performScrollTo().assertTextContains(saved.barcodePayload)
        field("Code content").performTextReplacement("Discarded QR content")
        onNodeWithContentDescription("Back").performClick()
        assertEquals(saved, fixture.coldEntries().single())
    }

    @Test
    fun importedWifiQrShowsCredentialsAndEditsTheSameEncryptedRecordWithoutDiscardingSourceExtensions() {
        val source = "WIFI:T:WPA;S:Office\\;East;P:s3cret\\;with\\:punctuation;H:true;X-vendor:keep\\;exact;;"
        val imported = assertIs<QrImportPreview.Password>(parseQrImport(source, { "imported-wifi" }, 100)).entry
        withPasswordUi("wifi-qr", seed = { upsert(imported) }) { fixture ->
            openPasswordListRow(imported.title)
            await(hasContentDescription("Edit"))
            assertDetailField(fixture, "Network name (SSID)", "Office;East")
            assertDetailField(fixture, "Password", "s3cret;with:punctuation", hidden = true)
            val before = fixture.file.readBytes()
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Network name (SSID)").assertTextContains("Office;East").performTextReplacement("Changed network")
            field("Password").performScrollTo().performTextReplacement("Changed-secret!")
            onNodeWithContentDescription("Back").performClick()
            assertContentEquals(before, fixture.file.readBytes())
            assertEquals(imported, fixture.coldEntries().single())
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Network name (SSID)").performTextReplacement("Changed network")
            field("Password").performScrollTo().performTextReplacement("Changed-secret!")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            assertEquals(imported.id, saved.id)
            assertEquals("Changed-secret!", saved.password)
            val metadata = Json.parseToJsonElement(saved.wifiMetadata).jsonObject
            assertEquals("Changed network", metadata.getValue("ssid").jsonPrimitive.content)
            assertEquals("WPA_WPA2", metadata.getValue("security").jsonPrimitive.content)
            assertTrue(metadata.getValue("hiddenNetwork").jsonPrimitive.boolean)
            assertEquals(source, metadata.getValue(WifiMetadataCodec.ORIGINAL_QR).jsonPrimitive.content)
            assertDetailField(fixture, "Network name (SSID)", "Changed network")
        }
    }

    @Test
    fun legacyWifiTextCanBeRenamedAndEditedWhileUnknownMetadataRemainsRecoverable() {
        val source = "WIFI:T:WPA;S:Legacy network;P:legacy-secret;H:false;X:future-token;;"
        val legacy = VaultEntry(id = "legacy-wifi", title = "Legacy Wi-Fi", username = "", password = "legacy-secret",
            loginType = VaultEntry.LOGIN_TYPE_WIFI, wifiMetadata = source)
        val unreadable = legacy.copy(id = "unknown-wifi", title = "Unknown Wi-Fi", wifiMetadata = "  FUTURE-WIFI-v7:{opaque}  ")
        withPasswordUi("wifi-legacy", seed = { upsert(legacy); upsert(unreadable) }) { fixture ->
            openPasswordListRow(legacy.title)
            await(hasContentDescription("Edit"))
            assertDetailField(fixture, "Network name (SSID)", "Legacy network")
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            field("Title *").performTextReplacement("Renamed legacy Wi-Fi")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            assertEquals(source, fixture.coldEntries().single { it.id == legacy.id }.wifiMetadata)
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            scrollToField("Network name (SSID)").performTextReplacement("Legacy edited network")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val upgraded = fixture.coldEntries().single { it.id == legacy.id }
            assertEquals(source, Json.parseToJsonElement(upgraded.wifiMetadata).jsonObject.getValue(WifiMetadataCodec.ORIGINAL_QR).jsonPrimitive.content)
            openPasswordListRow(unreadable.title)
            assertDetailField(fixture, "Password", unreadable.password, hidden = true)
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_content_editor"))
            field("Title *").performTextReplacement("Renamed unknown Wi-Fi")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val retained = fixture.coldEntries().single { it.id == unreadable.id }
            assertEquals(unreadable.wifiMetadata, retained.wifiMetadata)
            assertEquals(unreadable.password, retained.password)
            assertEquals("Renamed unknown Wi-Fi", retained.title)
        }
    }

    @Test
    fun originalBarcodePasswordPayloadDisplaysAndEditsWithoutDiscardingLegacyStorage() {
        val old = VaultEntry(id = "legacy-code", title = "Original barcode", username = "", password = "  payload with spaces  ", loginType = VaultEntry.LOGIN_TYPE_BARCODE)
        withPasswordUi("legacy-code", seed = { upsert(old) }) { fixture ->
            openPasswordListRow(old.title)
            await(hasContentDescription("Edit"))
            await(hasTestTag("password_barcode_preview_QR_CODE"))
            onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_barcode_preview_QR_CODE"))
            assertEquals(old.password, decodedPreview("password_barcode_preview_QR_CODE"))
            assertDetailField(fixture, "Code content", old.password)
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_classic_editor"))
            scrollToField("Code content").assertTextContains(old.password).performTextReplacement("  explicit new payload  ")
            onNodeWithTag("password_editor_save").performClick()
            await(hasContentDescription("Edit"))
            val saved = fixture.coldEntries().single()
            assertEquals(old.id, saved.id)
            assertEquals(old.password, saved.password)
            assertEquals("  explicit new payload  ", saved.barcodePayload)
            assertDetailField(fixture, "Code content", saved.barcodePayload)
        }
    }

    @Test
    fun legacyCustomNotesOtpAndPartialPaymentUseRealFieldActionsWithoutWriting() {
        val legacy = VaultEntry(id = "legacy-fields", title = "Legacy fields", username = "", password = "",
            creditCardCVV = "937", authenticatorKey = "JBSWY3DPEHPK3PXP", notes = "Long note preserved\nSecond line",
            customFields = listOf(VaultCustomField("protected", "Private custom", "Synthetic-custom-value", isProtected = true)))
        val expiry = legacy.copy(id = "expiry-only", title = "Expiry only", creditCardCVV = "", creditCardExpiry = "09/2030", notes = "", authenticatorKey = "", customFields = emptyList())
        withPasswordUi("legacy-fields", seed = { upsert(legacy); upsert(expiry) }) { fixture ->
            openPasswordListRow(legacy.title)
            await(hasContentDescription("Edit"))
            val before = fixture.file.readBytes()
            openLegacyPaymentDetail()
            assertWalletDetailField(fixture, "CVV", legacy.creditCardCVV, hidden = true)
            onNodeWithTag("embedded_wallet_detail_back").performClick()
            assertDetailField(fixture, "Verification key (optional)", legacy.authenticatorKey, hidden = true)
            assertDetailField(fixture, "Private custom", legacy.customFields.single().value, hidden = true)
            assertDetailField(fixture, "Notes", legacy.notes)
            openPasswordListRow(expiry.title)
            openLegacyPaymentDetail()
            assertWalletDetailField(fixture, "Expiry Date", expiry.creditCardExpiry)
            onNodeWithTag("embedded_wallet_detail_back").performClick()
            assertContentEquals(before, fixture.file.readBytes())
            assertEquals(setOf(legacy, expiry), fixture.coldEntries().toSet())
        }
    }

    private fun ComposeUiTest.openLegacyPaymentDetail() {
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_wallet_cover"))
        onNodeWithTag("password_wallet_cover").performClick()
        await(hasTestTag("embedded_wallet_detail_BANK_CARD"))
    }

    private fun ComposeUiTest.assertWalletDetailField(fixture: Fixture, label: String, text: String, hidden: Boolean = false) {
        val detail = hasAnyAncestor(hasTestTag("embedded_wallet_detail_BANK_CARD"))
        onNode(hasText(label) and detail).performScrollTo().assertExists()
        fun value(displayed: String) = onNode(hasTestTag("sensitive_field_value") and hasText(displayed) and detail)
        val initial = if (hidden) "••••••••" else text
        value(initial).performScrollTo().assertTextEquals(initial)
        // Use the shared field's actual menu; the wallet detail has no password-only row tags.
        value(initial).performClick()
        onNodeWithText("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { fixture.clipboard.last == text }
        if (hidden) {
            value(initial).performClick()
            onNodeWithText("Show").performClick()
            value(text).assertTextEquals(text)
            value(text).performClick()
            onNodeWithText("Hide").performClick()
        }
        value(initial).assertTextEquals(initial).performClick()
        onNodeWithText("Show in large text").performClick()
        await(hasTestTag("sensitive_field_large"))
        onNode(hasText(text) and hasAnyAncestor(hasTestTag("sensitive_field_large"))).assertExists()
        onNodeWithText("Close").performClick()
    }

    private fun ComposeUiTest.assertDetailField(fixture: Fixture, label: String, text: String, hidden: Boolean = false) {
        val parent = hasTestTag("password_detail_field_$label")
        onNodeWithTag("password_detail_list").performScrollToNode(parent)
        onNode(parent).performScrollTo()
        fun value() = onNode(hasTestTag("sensitive_field_value") and hasAnyAncestor(parent))
        value().assertTextEquals(if (hidden) "••••••••" else text)
        // Scroll the real viewport clear of the floating action strip before pointer clicks.
        val listBounds = onNodeWithTag("password_detail_list").fetchSemanticsNode().boundsInRoot
        if (value().fetchSemanticsNode().boundsInRoot.center.y > listBounds.bottom - 120f) {
            onNodeWithTag("password_detail_list").performTouchInput { swipeUp(startY = height * .75f, endY = height * .4f) }
        }
        onNode(hasContentDescription("Copy") and hasAnyAncestor(parent)).performClick()
        waitUntil(timeoutMillis = 5_000) { fixture.clipboard.last == text }
        if (hidden) {
            onNode(hasContentDescription("Show") and hasAnyAncestor(parent)).performClick()
            value().assertTextEquals(text)
            onNode(hasContentDescription("Hide") and hasAnyAncestor(parent)).performClick()
        }
        value().performClick()
        onNodeWithText("Show in large text").performClick()
        await(hasTestTag("sensitive_field_large"))
        onNode(hasText(text) and hasAnyAncestor(hasTestTag("sensitive_field_large"))).assertExists()
        onNodeWithText("Close").performClick()
    }

    private fun ComposeUiTest.openPasswordListRow(title: String) {
        // The two-pane detail repeats the title, including a clickable SSID value for Wi-Fi.
        // A real password row uniquely supports selection by long click inside the lazy list.
        val row = hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and
            hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        await(row)
        onAllNodes(row).assertCountEquals(1)
        onNode(row).performScrollTo().performClick()
        await(hasText(title) and hasAnyAncestor(hasTestTag("password-detail-pane")))
    }

    @Test
    fun detailActionsRevealCopyLargeTextAndDecodeBothDisplayedCodesWithoutWritingVault() = withPasswordUi("detail-actions") { fixture ->
        val secret = "P4ssword-FIELD-123"
        startEntry("Field actions")
        field("Password").performScrollTo().performTextInput(secret)
        onNodeWithTag("password_editor_save").performClick()
        await(hasContentDescription("Edit"))
        val saved = fixture.coldEntries().single()
        val before = fixture.file.readBytes()
        val parent = hasTestTag("password_detail_field_Password")
        fun valueNode() = onNode(hasTestTag("sensitive_field_value") and hasAnyAncestor(parent))
        fun action(label: String) = onNode(hasContentDescription(label) and hasAnyAncestor(parent))
        onNode(parent).performScrollTo()
        valueNode().assertTextEquals("••••••••")
        action("Copy").performClick()
        waitUntil(timeoutMillis = 5_000) { fixture.clipboard.last == secret }
        action("Show").performClick()
        valueNode().assertTextEquals(secret)
        action("Hide").performClick()
        valueNode().assertTextEquals("••••••••")
        valueNode().performClick()
        onNodeWithText("Show in large text").performClick()
        await(hasTestTag("sensitive_field_large"))
        onNode(hasText(secret) and hasAnyAncestor(hasTestTag("sensitive_field_large"))).assertExists()
        onNodeWithText("Close").performClick()
        valueNode().performClick()
        onNodeWithText("Show as QR / barcode").performClick()
        await(hasTestTag("field_barcode_preview_QR_CODE"))
        assertEquals(secret, decodedPreview("field_barcode_preview_QR_CODE"))
        onNodeWithTag("field_barcode_format_CODE_128").performClick()
        await(hasTestTag("field_barcode_preview_CODE_128"))
        assertEquals(secret, decodedPreview("field_barcode_preview_CODE_128"))
        capture(fixture, "linear-code")
        onNodeWithContentDescription("Close").performClick()
        valueNode().assertTextEquals("••••••••")
        assertContentEquals(before, fixture.file.readBytes())
        assertEquals(saved, fixture.coldEntries().single())
        valueNode().performClick()
        onNodeWithText("Show in large text").performClick()
        // Invoke the real app background callback while the sensitive overlay is open.
        runOnIdle { fixture.lifecycle.background() }
        await(hasText("Unlock"))
        onNodeWithTag("sensitive_field_large").assertDoesNotExist()
        onNodeWithText(secret).assertDoesNotExist()
    }

    @Test
    fun smallPlusKeepsFullPrivateScopesAndAttachmentsWhileProjectContentEntryRemainsSeparate() {
        val picker = ScriptedPicker().apply { enqueue("account-b.txt", byteArrayOf(2, 4)); enqueue("account-a.txt", byteArrayOf(1, 3)) }
        withPasswordUi("independent-scope", fileGateway = picker, seed = {
            upsert(VaultEntry("source", "Independent source", "account-a", "Secret-A", notes = "Long A", email = "private-a@example.invalid",
                creditCardNumber = "synthetic-card-a", creditCardCVV = "synthetic-cvv-a",
                customFields = listOf(VaultCustomField("c1", "Same title", "one", true), VaultCustomField("c2", "Same title", "two"),
                    VaultCustomField("opaque", "monica.content.future", "opaque-a", true))))
        }) { fixture ->
            openPasswordListRow("Independent source")
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_independent_add"))
            editorList().performScrollToNode(hasTestTag("password_content_add"))
            onNodeWithTag("password_content_add").performClick()
            await(hasTestTag("add_project_credential"))
            onNodeWithTag("add_project_credential").performClick()
            await(hasTestTag("password_editor_save"))
            onNodeWithTag("password_independent_add").assertDoesNotExist()
            onNodeWithTag("independent_editor").assertDoesNotExist()
            onNodeWithContentDescription("Back").performClick()
            await(hasContentDescription("Edit"))
            onNodeWithContentDescription("Edit").performClick()
            await(hasTestTag("password_independent_add"))
            onNodeWithTag("password_independent_add").performClick()
            await(hasTestTag("independent_editor"))
            scrollToField("Username").performTextInput("account-b")
            scrollToField("Password").performTextInput("Secret-B")
            scrollToField("Note").performTextInput("Short B")
            editorList().performScrollToNode(hasTestTag("password_tags"))
            onNodeWithTag("password_tags").performTextInput("private, work")
            openNotes()
            field("Notes").performTextInput("Long B")
            onNodeWithTag("content_detail_back").performClick()
            addIndependentAttachment()
            await(hasText("account-b.txt"))
            onNodeWithTag("content_detail_back").performClick()
            chooseIndependent(0)
            scrollToField("Username").assertTextContains("account-a")
            editorList().performScrollToNode(hasTestTag("content_panel_NOTES"))
            onNodeWithTag("content_panel_NOTES").performClick()
            await(hasTestTag("content_detail_NOTES"))
            field("Notes").assertTextContains("Long A")
            onNodeWithTag("content_detail_back").performClick()
            addIndependentAttachment()
            await(hasText("account-a.txt"))
            onNodeWithText("account-b.txt").assertDoesNotExist()
            onNodeWithTag("content_detail_back").performClick()
            chooseIndependent(null)
            scrollToField("Title *").performTextReplacement("Shared independent title")
            capture(fixture, "common-fields")
            chooseIndependent(1)
            capture(fixture, "account-b-private")
            val tags = onNodeWithTag("password_tags").fetchSemanticsNode().boundsInRoot
            for (section in listOf("NOTES", "ATTACHMENTS")) {
                val panel = onNodeWithTag("content_panel_$section").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val handle = onNodeWithTag("independent_editor_drag_$section", useUnmergedTree = true).fetchSemanticsNode()
                assertEquals(tags.left, panel.left)
                assertEquals(tags.right, panel.right)
                assertTrue(panel.contains(handle.boundsInRoot.center))
            }
            onNodeWithTag("independent_save").performClick()
            await(hasContentDescription("Edit"))
            val rows = fixture.coldEntries().associateBy { it.username }
            assertEquals(setOf("account-a", "account-b"), rows.keys)
            assertTrue(rows.values.all { it.title == "Shared independent title" && it.passwordGroupId == null })
            assertEquals(2, rows.values.map { it.localPasswordProjectIdentity() }.distinct().size)
            val a = rows.getValue("account-a"); val b = rows.getValue("account-b")
            assertEquals("source", a.id); assertNotEquals(a.id, b.id)
            assertEquals("Long A", a.notes); assertEquals("Long B", b.notes)
            assertEquals(listOf("private", "work"), com.monicapass.kmp.domain.PasswordTags.read(b.customFields))
            assertTrue(com.monicapass.kmp.domain.PasswordTags.read(a.customFields).isEmpty())
            assertEquals("private-a@example.invalid", a.email); assertTrue(b.email.isEmpty())
            assertEquals("synthetic-card-a", a.creditCardNumber); assertTrue(b.creditCardNumber.isEmpty() && b.creditCardCVV.isEmpty())
            assertEquals(listOf("one", "two"), a.customFields.filter { it.title == "Same title" }.map { it.value })
            assertEquals(listOf("one", "two"), b.customFields.filter { it.title == "Same title" }.map { it.value })
            assertTrue(a.customFields.any { it.id == "opaque" && it.value == "opaque-a" }); assertFalse(b.customFields.any { it.id == "opaque" })
            assertEquals("Short B", ProjectCredentialGroup.read(b.customFields)?.note)
            assertEquals("account-a.txt", a.attachments.single().fileName); assertEquals("account-b.txt", b.attachments.single().fileName)
            assertContentEquals(byteArrayOf(1, 3), fixture.coldAttachment(a.attachments.single().id))
            assertContentEquals(byteArrayOf(2, 4), fixture.coldAttachment(b.attachments.single().id))
        }
    }

    @Test
    fun cancellingIndependentParentDiscardsChildContentAndEveryAttachmentWithoutWritingVault() {
        val picker = ScriptedPicker().apply { enqueue("cancelled.txt", byteArrayOf(8, 9)) }
        withPasswordUi("independent-cancel", fileGateway = picker) { fixture ->
            val before = fixture.file.readBytes()
            startEntry("Cancelled independent batch")
            onNodeWithTag("password_independent_add").performClick()
            await(hasTestTag("independent_editor"))
            scrollToField("Username").performTextInput("discarded-account")
            openBlock(PasswordContentBlocks.Kind.API_TOKEN)
            onNodeWithTag("block_title").performTextInput("Discarded block")
            onNodeWithTag("block_field_token").performTextInput("Discarded token")
            onNodeWithTag("block_save").performClick()
            await(hasTestTag("independent_save"))
            addIndependentAttachment()
            await(hasText("cancelled.txt"))
            onNodeWithTag("content_detail_back").performClick()
            capture(fixture, "child-saved-parent-draft")
            assertContentEquals(before, fixture.file.readBytes()); assertTrue(fixture.coldEntries().isEmpty())
            onNodeWithContentDescription("Back").performClick()
            await(hasContentDescription("Add Password"))
            waitUntil(timeoutMillis = 15_000) { File(fixture.directory, "attachments").walkTopDown().none { it.isFile } }
            assertTrue(fixture.coldEntries().isEmpty()); assertContentEquals(before, fixture.file.readBytes())
        }
    }

    @Test
    fun lateFileSelectionTargetsTheInitiatingAccountAndRemovedAccountsCannotReceiveIt() {
        val picker = ScriptedPicker()
        val pendingB = picker.enqueuePending()
        val pendingC = picker.enqueuePending()
        withPasswordUi("independent-late-file", fileGateway = picker) { fixture ->
            val before = fixture.file.readBytes()
            startEntry("Late picker batch")
            onNodeWithTag("password_independent_add").performClick()
            await(hasTestTag("independent_editor"))
            scrollToField("Username").performTextInput("account-b")
            addIndependentAttachment()
            waitUntil(timeoutMillis = 15_000) { picker.calls == 1 }
            onNodeWithTag("content_detail_back").performClick()
            chooseIndependent(0)
            onNodeWithTag("independent_save").performClick()
            onNodeWithTag("independent_save").assertIsNotEnabled()
            assertContentEquals(before, fixture.file.readBytes())
            pendingB.complete(ExchangeFile("late-b.txt", byteArrayOf(7, 8)))
            chooseIndependent(1)
            editorList().performScrollToNode(hasTestTag("content_panel_ATTACHMENTS"))
            onNodeWithTag("content_panel_ATTACHMENTS").performClick()
            await(hasText("late-b.txt"))
            onNodeWithTag("content_detail_back").performClick()
            onNodeWithTag("independent_add").performClick()
            await(hasTestTag("independent_editor"))
            scrollToField("Username").performTextInput("removed-c")
            addIndependentAttachment()
            waitUntil(timeoutMillis = 15_000) { picker.calls == 2 }
            onNodeWithTag("content_detail_back").performClick()
            onNodeWithTag("independent_picker").performClick()
            await(hasTestTag("independent_remove_2"))
            onNodeWithTag("independent_remove_2").performClick()
            onNode(hasText("Delete") and hasClickAction()).performClick()
            await(hasTestTag("independent_editor"))
            pendingC.complete(ExchangeFile("removed-c.txt", byteArrayOf(5, 6)))
            waitUntil(timeoutMillis = 15_000) { picker.completed == 2 }
            // UI save remains gated until the removed owner's late result has been cleaned.
            waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("independent_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            capture(fixture, "after-removed-account")
            onNodeWithTag("independent_save").performClick()
            await(hasContentDescription("Edit"))
            val rows = fixture.coldEntries()
            assertEquals(2, rows.size)
            assertTrue(rows.none { it.username == "removed-c" })
            assertTrue(rows.single { it.username.isEmpty() }.attachments.isEmpty())
            val b = rows.single { it.username == "account-b" }
            assertEquals("late-b.txt", b.attachments.single().fileName)
            assertContentEquals(byteArrayOf(7, 8), fixture.coldAttachment(b.attachments.single().id))
        }
    }

    private fun ComposeUiTest.chooseIndependent(index: Int?) {
        onNodeWithTag("independent_picker").performClick()
        val tag = index?.let { "independent_choose_$it" } ?: "independent_choose_common"
        await(hasTestTag(tag))
        // Common Info is the fixed header above the scrollable credential rows.
        if (index == null) onNodeWithTag(tag).assertIsDisplayed().performClick()
        else onNodeWithTag(tag).performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
    }

    private fun ComposeUiTest.addIndependentAttachment() {
        editorList().performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_content_add").performClick()
        await(hasTestTag("password_content_choose_ATTACHMENTS"))
        onNodeWithTag("password_content_choose_ATTACHMENTS").performScrollTo().performClick()
        await(hasTestTag("content_detail_ATTACHMENTS"))
        onNode(hasContentDescription("Add") and hasAnyAncestor(hasTestTag("content_detail_ATTACHMENTS"))).performClick()
    }

    private fun ComposeUiTest.openNotes() {
        editorList().performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_content_add").performClick()
        await(hasTestTag("password_content_choose_NOTES"))
        onNodeWithTag("password_content_choose_NOTES").performScrollTo().performClick()
        await(hasTestTag("content_detail_NOTES"))
    }

    private fun ComposeUiTest.decodedPreview(tag: String): String {
        val bitmap = onNodeWithTag(tag).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val bytes = ByteArrayOutputStream().use { output -> ImageIO.write(image, "png", output); output.toByteArray() }
        return try { assertNotNull(decodeBarcodeImage(bytes), "Displayed code must decode").rawValue } finally { bytes.fill(0) }
    }

    private fun ComposeUiTest.startEntry(title: String) {
        onNodeWithContentDescription("Add Password").performClick()
        await(hasText("Title *") and hasSetTextAction())
        field("Title *").performTextInput(title)
    }

    private fun ComposeUiTest.openBlock(kind: PasswordContentBlocks.Kind) {
        editorList().performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_content_add").performClick()
        await(hasTestTag("block_add_${kind.name}"))
        onNodeWithTag("block_add_${kind.name}").performClick()
        await(hasTestTag("content_block_editor"))
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(conditionDescription = matcher.description, timeoutMillis = 30_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())
    private fun ComposeUiTest.editorList() = onNode(hasTestTag("password_content_editor") or hasTestTag("password_classic_editor") or hasTestTag("independent_editor"))
    private fun ComposeUiTest.scrollToField(label: String): SemanticsNodeInteraction {
        editorList().performScrollToNode(hasText(label) and hasSetTextAction())
        return field(label)
    }

    private fun withPasswordUi(name: String, seed: suspend SecureVaultService.() -> Unit = {}, fileGateway: ExchangeFileGateway = UnavailableExchangeFileGateway, body: ComposeUiTest.(Fixture) -> Unit) {
        val directory = Files.createTempDirectory("monica-password-interaction-").toFile()
        val fixture = Fixture(directory, name)
        val service = fixture.service()
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", customization = UiCustomizationPreferences(passwordContentEditorEnabled = false)))
                service.seed()
                service.lock()
            }
            runDesktopComposeUiTest(width = 1180, height = 800) {
                setContent { App(vaultService = service, fileGateway = fileGateway,
                    remoteTransportFactory = UnavailableRemoteTransportFactory, nowEpochMillis = System::currentTimeMillis,
                    sensitiveClipboard = fixture.clipboard, lifecycleLock = fixture.lifecycle, screenCaptureProtection = {}) }
                await(hasText("Unlock"))
                field("Master Password").performTextInput(MASTER)
                onNodeWithText("Unlock").performClick()
                await(hasContentDescription("Add Password"))
                body(fixture)
            }
        } finally {
            service.close()
            Locale.setDefault(previousLocale)
            directory.deleteRecursively()
        }
    }

    private fun ComposeUiTest.capture(fixture: Fixture, checkpoint: String) {
        waitForIdle()
        val roots = onAllNodes(isRoot())
        val root = roots[roots.fetchSemanticsNodes().lastIndex]
        val bitmap = root.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        assertTrue(pixels.asSequence().distinct().take(8).count() >= 8)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val evidence = File(checkNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "password-interactions").apply { mkdirs() }
        ImageIO.write(image, "png", File(evidence, "${fixture.name}-$checkpoint.png"))
        File(evidence, "${fixture.name}-$checkpoint.txt").writeText("Compose raster test host, not native OS screenshot.\n" + root.printToString())
    }

    private class Fixture(val directory: File, val name: String) {
        val file = File(directory, "vault.mkv")
        val clipboard = MemoryClipboard()
        val lifecycle = TestLifecycle()
        fun service() = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000),
            attachmentStorage = JvmFileAttachmentBlobStorage(File(directory, "attachments")), workerContext = Dispatchers.IO.limitedParallelism(1))
        fun coldEntries(): List<VaultEntry> = runBlocking {
            val cold = service()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                assertFalse(cold.getUiPreferences().customization.passwordContentEditorEnabled,
                    "The legacy preference remains unchanged; active entry type selects the editor")
                cold.getAll().also { rows ->
                    val encrypted = file.readBytes().decodeToString()
                    rows.forEach { row ->
                        assertFalse(encrypted.contains(row.title))
                        if (row.password.isNotEmpty()) assertFalse(encrypted.contains(row.password))
                    }
                }
            } finally { cold.close() }
        }
        fun coldAttachment(id: String): ByteArray = runBlocking {
            val cold = service()
            try { assertIs<VaultOpenResult.Success>(cold.unlock(MASTER)); cold.readAttachmentContent(id) }
            finally { cold.close() }
        }
    }

    private class ScriptedPicker : ExchangeFileGateway {
        private val results = java.util.concurrent.ConcurrentLinkedQueue<CompletableDeferred<ExchangeFile?>>()
        @Volatile var calls = 0
        @Volatile var completed = 0
        fun enqueuePending() = CompletableDeferred<ExchangeFile?>().also { results.add(it) }
        fun enqueue(name: String, bytes: ByteArray) { enqueuePending().complete(ExchangeFile(name, bytes)) }
        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? {
            calls++
            return checkNotNull(results.poll()).await().also { completed++ }
        }
        override suspend fun save(request: ExchangeSaveRequest): String? = error("No exports expected")
    }

    private class MemoryClipboard : SensitiveClipboard {
        @Volatile var last: String? = null
        override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { last = text }
        override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
            if (!current()) return false
            last = text
            return true
        }
        override fun clearOwned() { last = null }
        override fun close() { clearOwned() }
    }

    private class TestLifecycle : AppLifecycleLock {
        private var onBackground: (() -> Unit)? = null
        override fun attach(onBackground: () -> Unit) { this.onBackground = onBackground }
        override fun detach() { onBackground = null }
        override fun updateGracePeriodMillis(gracePeriodMillis: Long) = Unit
        fun background() = checkNotNull(onBackground).invoke()
    }

    private companion object { const val MASTER = "Synthetic-Interaction-Master!" }
}
