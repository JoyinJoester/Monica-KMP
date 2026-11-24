package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class VaultAppStateTest {
    @Test
    fun createUnlockMutateAndLockUseSecureVault() = runTest {
        val service = service()
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })

        state.initialize()
        advanceUntilIdle()
        assertFalse(state.vaultExists)

        state.createVault("master-password", "master-password")
        advanceUntilIdle()
        assertTrue(state.vaultExists)
        assertTrue(state.isUnlocked)

        state.addEntry("Example", "user", "secret", "https://example.com")
        advanceUntilIdle()
        assertEquals(1, state.entries.size)

        state.toggleFavorite()
        advanceUntilIdle()
        assertTrue(state.selectedEntry?.isFavorite == true)

        state.deleteSelected()
        advanceUntilIdle()
        assertFalse(state.entries.single().isDeleted)
        state.confirmSecureItemsDeletion("wrong-password")
        advanceUntilIdle()
        assertFalse(state.entries.single().isDeleted)
        state.confirmSecureItemsDeletion("master-password")
        advanceUntilIdle()
        assertTrue(state.visibleEntries.isEmpty())
        assertTrue(state.entries.single().isDeleted)
        assertEquals(null, state.selectedEntry)

        state.lock()
        assertFalse(state.isUnlocked)
        assertTrue(state.entries.isEmpty())
        advanceUntilIdle()
        assertFalse(state.isUnlocked)
        assertTrue(state.entries.isEmpty())
    }

    @Test
    fun incorrectPasswordLeavesStateLocked() = runTest {
        val storage = MemoryVaultStorage()
        val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
        SecureVaultService(storage, crypto).apply {
            create("master-password")
            lock()
        }
        val state = VaultAppState(
            SecureVaultService(storage, crypto),
            this,
            nowEpochMillis = { 1_000 },
        )

        state.initialize()
        advanceUntilIdle()
        state.unlock("wrong-password")
        advanceUntilIdle()

        assertFalse(state.isUnlocked)
        assertEquals("主密码错误", state.accessError)
    }

    @Test
    fun filterMatchesTitleUsernameAndWebsite() {
        val entries = listOf(
            VaultEntry("1", "GitHub", "doow", "secret", "https://github.com"),
            VaultEntry("2", "Microsoft", "joy@example.com", "secret", "https://microsoft.com"),
        )

        assertEquals(listOf("1"), filterVaultEntries(entries, "github").map { it.id })
        assertEquals(listOf("2"), filterVaultEntries(entries, "joy@").map { it.id })
        assertEquals(2, filterVaultEntries(entries, "https://").size)
    }

    @Test
    fun categoryAndQuickFiltersCanBeCombined() {
        val entries = listOf(
            VaultEntry(
                id = "1",
                title = "GitHub",
                username = "doow",
                password = "secret",
                notes = "work account",
                isFavorite = true,
                category = "工作",
                hasAuthenticator = true,
            ),
            VaultEntry("2", "Microsoft", "doow", "secret", category = "工作"),
            VaultEntry(
                id = "3",
                title = "Home",
                username = "doow",
                password = "secret",
                notes = "personal account",
                isFavorite = true,
                category = "个人",
                hasAuthenticator = true,
            ),
        )

        assertEquals(
            listOf("1"),
            filterVaultEntries(
                entries = entries,
                query = "",
                favoriteOnly = true,
                notesOnly = true,
                authenticatorOnly = true,
                category = "工作",
            ).map(VaultEntry::id),
        )
    }

    @Test
    fun editingPreservesEntryMetadata() = runTest {
        val service = service()
        service.create("master-password")
        val original = VaultEntry(
            id = "1",
            title = "GitHub",
            username = "old-user",
            password = "old-secret",
            isFavorite = true,
            category = "工作",
            hasAuthenticator = true,
            sourceLabel = "KeePass",
            isArchived = true,
        )
        service.upsert(original)
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })
        state.unlock("master-password")
        advanceUntilIdle()
        assertTrue(state.visibleEntries.isEmpty())
        assertEquals(null, state.selectedEntry)

        state.saveEntry(
            existingId = original.id,
            title = "GitHub Updated",
            username = "new-user",
            password = "new-secret",
            website = "https://github.com",
            notes = "updated",
            category = "开发",
        )
        advanceUntilIdle()

        val persisted = service.getAll().single { it.id == original.id }
        assertEquals("GitHub Updated", persisted.title)
        assertEquals("开发", persisted.category)
        assertTrue(persisted.isFavorite)
        assertTrue(persisted.hasAuthenticator)
        assertTrue(persisted.isArchived)
        assertEquals("KeePass", persisted.sourceLabel)

        val updated = state.selectedEntry
        assertEquals(original.id, state.selectedEntryId)
        assertEquals("GitHub Updated", updated?.title)
        assertEquals("开发", updated?.category)
        assertTrue(updated?.isFavorite == true)
        assertTrue(updated?.hasAuthenticator == true)
        assertTrue(updated?.isArchived == true)
        assertEquals("KeePass", updated?.sourceLabel)

        state.updateUiCustomizationPreferences(
            state.uiCustomizationPreferences.copy(smartDeduplicationEnabled = true),
        )
        advanceUntilIdle()
        assertEquals(null, state.selectedEntry)
    }

    @Test
    fun fullLocalEditorDraftPreservesExternalAttachmentsAndAddsHistory() = runTest {
        val service = service()
        service.create("master-password")
        val original = providerEditorFixture().copy(
            id = "local-entry", bitwardenVaultId = null, bitwardenCipherId = null,
            bitwardenFolderId = null, bitwardenRevisionDate = null,
        )
        service.saveEntry(original, 100)
        val state = VaultAppState(service, this, nowEpochMillis = { 200 })
        state.unlock("master-password")
        advanceUntilIdle()

        state.saveEntry(
            existingId = original.id,
            draft = PasswordEntryDraft.fromEntry(original).copy(
                title = "Updated", password = "new-password", email = "mail@example.com",
            ),
        )
        advanceUntilIdle()

        val updated = state.selectedEntry
        assertEquals(null, state.operationError)
        assertEquals("Updated", updated?.title)
        assertEquals("new-password", updated?.password)
        assertEquals("mail@example.com", updated?.email)
        assertEquals(null, updated?.bitwardenVaultId)
        assertEquals(null, updated?.bitwardenCipherId)
        assertEquals(original.attachments, updated?.attachments)
        assertEquals(VaultAttachment.SOURCE_BITWARDEN, updated?.attachments?.single()?.source)
        assertEquals(original.customFields, updated?.customFields)
        assertEquals(listOf("old-password"), updated?.passwordHistory?.map { it.password })
        assertEquals(updated, service.getAll().single())
    }

    @Test
    fun localEditorRejectsProviderOwnedEntryWithoutChangingAnyStoredBytes() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        service.create("master-password")
        val original = providerEditorFixture()
        service.saveEntry(original, 100)
        val state = VaultAppState(service, this, nowEpochMillis = { 200 })
        state.unlock("master-password")
        advanceUntilIdle()
        val before = service.getAll()
        val ciphertext = checkNotNull(storage.read())

        state.saveEntry(original.id, PasswordEntryDraft.fromEntry(original).copy(
            title = "Rejected replacement", password = "must-not-be-saved", email = "rejected@example.com",
        ))
        advanceUntilIdle()

        assertEquals("Project changed; reopen before saving", state.operationError)
        assertFalse(state.editorSaveBusy)
        assertEquals(before, state.entries)
        assertEquals(before, service.getAll())
        assertContentEquals(ciphertext, storage.read())
        assertEquals("cipher", service.getAll().single().bitwardenCipherId)
        assertEquals("folder", service.getAll().single().bitwardenFolderId)
        assertEquals(original.attachments, service.getAll().single().attachments)
        assertTrue(service.getAll().single().passwordHistory.isEmpty())
    }

    private fun providerEditorFixture() = VaultEntry(
        id = "provider-entry",
        title = "Original",
        username = "user",
        password = "old-password",
        bitwardenVaultId = 7,
        bitwardenCipherId = "cipher",
        bitwardenFolderId = "folder",
        bitwardenRevisionDate = "revision",
        customFields = listOf(VaultCustomField("field", "PIN", "1234", true)),
        attachments = listOf(
            VaultAttachment(
                id = "attachment",
                source = VaultAttachment.SOURCE_BITWARDEN,
                fileName = "file.pdf",
                sizeBytes = 100,
                createdAtEpochMillis = 1,
                updatedAtEpochMillis = 1,
            ),
        ),
    )

    @Test
    fun searchIndexesPublicFieldsButNotProtectedValues() {
        val entry = VaultEntry(
            id = "1",
            title = "Example",
            username = "user",
            password = "secret",
            email = "mail@example.com",
            customFields = listOf(
                VaultCustomField("public", "Department", "Engineering"),
                VaultCustomField("private", "Recovery", "hidden-answer", isProtected = true),
            ),
        )

        assertEquals(listOf("1"), filterVaultEntries(listOf(entry), "mail@").map { it.id })
        assertEquals(listOf("1"), filterVaultEntries(listOf(entry), "engineering").map { it.id })
        assertTrue(filterVaultEntries(listOf(entry), "hidden-answer").isEmpty())
    }

    @Test
    fun widePaneSaveKeepsAuthenticatorEditorOpenOnSavedItem() = runTest {
        val state = VaultAppState(service(), this, nowEpochMillis = { 1_000 })
        state.createVault("master-password", "master-password")
        advanceUntilIdle()
        state.openSecondaryEditor(null)
        val item = VaultSecureItem(
            id = state.createItemId(),
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = "GitHub OTP",
            authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP"),
        )

        state.saveSecureItem(item, closeEditorAfterSave = false)
        advanceUntilIdle()

        assertTrue(state.isSecondaryEditorOpen)
        assertEquals(item.id, state.secondaryEditorItemId)
        assertEquals(item.id, state.secureItems.single().id)
    }

    @Test
    fun secondaryCrudUpdatesUiStateAndLockClearsSensitiveMemory() = runTest {
        val service = service()
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })
        state.createVault("master-password", "master-password")
        advanceUntilIdle()

        state.saveSecureItem(
            VaultSecureItem(
                id = state.createItemId(),
                itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "GitHub OTP",
                authenticator = VaultAuthenticatorData(
                    secret = "JBSWY3DPEHPK3PXP",
                    issuer = "GitHub",
                    accountName = "account@example.com",
                ),
            ),
        )
        state.saveSecureItem(
            VaultSecureItem(
                id = state.createItemId(),
                itemType = VaultSecureItemType.NOTE,
                title = "Recovery",
                note = VaultNoteData("private note", listOf("recovery")),
            ),
        )
        state.saveSecureItem(
            VaultSecureItem(
                id = state.createItemId(),
                itemType = VaultSecureItemType.BANK_CARD,
                title = "Main card",
                bankCard = VaultBankCardData("4111111111111111", "Monica", "12", "2030"),
            ),
        )
        state.savePasskey(
            VaultPasskey(
                id = state.createItemId(),
                credentialId = "credential",
                rpId = "example.com",
                rpName = "Example",
                userId = "user-id",
                userName = "account@example.com",
                userDisplayName = "Account",
                publicKey = "public-key",
                privateKeyReference = "platform-reference",
            ),
        )
        advanceUntilIdle()

        assertEquals(3, state.secureItems.size)
        assertEquals(1, state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR).size)
        assertEquals(1, state.visiblePasskeys.size)

        state.searchQuery = "github"
        assertEquals(1, state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR).size)
        state.searchQuery = "JBSWY3DPEHPK3PXP"
        assertTrue(state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR).isEmpty())
        state.searchQuery = "4111111111111111"
        assertEquals(1, state.visibleSecureItems(VaultSecureItemType.BANK_CARD).size)

        state.deletePasskey(state.passkeys.single().id)
        advanceUntilIdle()
        assertTrue(state.passkeys.isEmpty())

        state.updateThemeMode(VaultThemeMode.DARK)
        state.setDestinationVisible(VaultDestination.GENERATOR, false)
        advanceUntilIdle()
        assertEquals(VaultThemeMode.DARK, state.themeMode)
        assertTrue(VaultDestination.GENERATOR !in state.visibleDestinations)

        state.lock()
        state.unlock("master-password")
        advanceUntilIdle()
        assertEquals(VaultThemeMode.DARK, state.themeMode)
        assertTrue(VaultDestination.GENERATOR !in state.visibleDestinations)

        state.lock()
        advanceUntilIdle()
        assertTrue(state.secureItems.isEmpty())
        assertTrue(state.passkeys.isEmpty())
    }

    @Test
    fun uiCustomizationPreferencesPersistAcrossLockAndUnlock() = runTest {
        val service = service()
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })
        state.createVault("master-password", "master-password")
        advanceUntilIdle()

        state.updateUiCustomizationPreferences(
            state.uiCustomizationPreferences.copy(
                passwordListQuickFiltersEnabled = true,
                passwordCardDisplayFields = listOf(UiCustomizationPreferences.PASSWORD_FIELD_USERNAME),
                copyNextCodeWhenExpiring = true,
                validatorProgressBarStyle = UiCustomizationPreferences.PROGRESS_STYLE_WAVE,
            ),
        )
        advanceUntilIdle()
        state.lock()
        state.unlock("master-password")
        advanceUntilIdle()

        assertTrue(state.uiCustomizationPreferences.passwordListQuickFiltersEnabled)
        assertEquals(
            UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME,
            state.uiCustomizationPreferences.passwordCardDisplayMode,
        )
        assertTrue(state.uiCustomizationPreferences.copyNextCodeWhenExpiring)
        assertEquals(
            UiCustomizationPreferences.PROGRESS_STYLE_WAVE,
            state.uiCustomizationPreferences.validatorProgressBarStyle,
        )
    }

    @Test
    fun languagePreferencePersistsAcrossLockAndUnlock() = runTest {
        val service = service()
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })
        state.createVault("master-password", "master-password")
        advanceUntilIdle()

        state.updateLanguage(VaultLanguage.JAPANESE)
        advanceUntilIdle()
        assertEquals(VaultLanguage.JAPANESE, state.language)
        assertEquals("ja", service.getUiPreferences().language)

        state.lock()
        state.unlock("master-password")
        advanceUntilIdle()

        assertEquals(VaultLanguage.JAPANESE, state.language)
    }

    @Test
    fun customColorSeedsPersistEncryptedAndReactivateCustomScheme() = runTest {
        val service = service()
        val state = VaultAppState(service, this, nowEpochMillis = { 1_000 })
        state.createVault("master-password", "master-password")
        advanceUntilIdle()
        val seeds = CustomColorSeeds(
            primary = 0x001565C0L,
            secondary = 0xFF0277BDL,
            tertiary = 0xFF26C6DAL,
            neutral = 0xFF4F616EL,
            neutralVariant = 0xFF4A6376L,
        )

        state.updateCustomColorSeeds(seeds)
        advanceUntilIdle()
        assertEquals(VaultColorScheme.CUSTOM, state.colorScheme)
        assertEquals(0xFF1565C0L, state.customColorSeeds.primary)

        state.lock()
        state.unlock("master-password")
        advanceUntilIdle()

        assertEquals(VaultColorScheme.CUSTOM, state.colorScheme)
        assertEquals(seeds.normalized(), state.customColorSeeds)
        assertEquals(seeds.normalized(), service.getUiPreferences().customColorSeeds)
    }

    private fun service() = SecureVaultService(
        MemoryVaultStorage(),
        JvmVaultCrypto(defaultKdfIterations = 10_000),
    )
}
