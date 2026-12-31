package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthenticatorEditorDraftTest {
    @Test
    fun editedDraftPersistsAllExposedFieldsWithoutDroppingProviderMetadata() {
        val existing = VaultSecureItem(
            id = "auth-1",
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = "Old",
            notes = "old notes",
            isFavorite = false,
            sortOrder = 7,
            categoryId = "old-category",
            keepassDatabaseId = 42,
            keepassGroupPath = "/Internet",
            replicaGroupId = "replica-auth-1",
            authenticator = VaultAuthenticatorData(
                secret = "JBSWY3DPEHPK3PXP",
                issuer = "Old issuer",
                accountName = "old@example.com",
                link = "https://old.example.com",
                associatedApp = "com.old.app",
                boundPasswordId = "password-old",
                legacyBoundPasswordId = 99,
                steamId = "76561198000000000",
                steamAccessToken = "access",
                steamRefreshToken = "refresh",
                steamLoginSecure = "76561198000000000||access",
                steamSessionId = "session",
                steamRawJson = "{\"preserve\":true}",
            ),
        )

        val saved = AuthenticatorEditorDraft.from(existing, null).copy(
            title = "GitHub OTP",
            notes = "production account",
            secret = "jbsw y3dp-ehpk3pxp",
            issuer = "GitHub",
            accountName = "name@example.com",
            period = "45",
            digits = "8",
            algorithm = "sha256",
            isFavorite = true,
            categoryId = "work",
            link = " https://github.com ",
            associatedApp = " com.github.android ",
            boundPasswordId = "password-new",
            customIconType = VaultEntry.ICON_TYPE_SIMPLE,
            customIconValue = "key",
            customIconUpdatedAt = 1234,
        ).toItem(existing, createId = { error("Existing item must retain its id") })

        assertEquals("auth-1", saved.id)
        assertEquals("GitHub OTP", saved.title)
        assertEquals("production account", saved.notes)
        assertTrue(saved.isFavorite)
        assertEquals("work", saved.categoryId)
        assertEquals(7, saved.sortOrder)
        assertEquals(42, saved.keepassDatabaseId)
        assertEquals("/Internet", saved.keepassGroupPath)
        assertEquals("replica-auth-1", saved.replicaGroupId)
        assertEquals("JBSWY3DPEHPK3PXP", saved.authenticator?.secret)
        assertEquals("GitHub", saved.authenticator?.issuer)
        assertEquals("name@example.com", saved.authenticator?.accountName)
        assertEquals(45, saved.authenticator?.period)
        assertEquals(8, saved.authenticator?.digits)
        assertEquals("SHA256", saved.authenticator?.algorithm)
        assertEquals("https://github.com", saved.authenticator?.link)
        assertEquals("com.github.android", saved.authenticator?.associatedApp)
        assertEquals("password-new", saved.authenticator?.boundPasswordId)
        assertEquals(99, saved.authenticator?.legacyBoundPasswordId)
        assertEquals("76561198000000000", saved.authenticator?.steamId)
        assertEquals("access", saved.authenticator?.steamAccessToken)
        assertEquals("refresh", saved.authenticator?.steamRefreshToken)
        assertEquals("76561198000000000||access", saved.authenticator?.steamLoginSecure)
        assertEquals("session", saved.authenticator?.steamSessionId)
        assertEquals(VaultEntry.ICON_TYPE_SIMPLE, saved.authenticator?.customIconType)
        assertEquals("key", saved.authenticator?.customIconValue)
        assertEquals("{\"preserve\":true}", saved.authenticator?.steamRawJson)
    }

    @Test
    fun draftValidationRequiresNameAndSecretAndRejectsInvalidOtpParameters() {
        val valid = AuthenticatorEditorDraft.from(null, null).copy(
            title = "OTP",
            secret = "JBSWY3DPEHPK3PXP",
        )
        assertTrue(valid.canSave)
        assertNull(valid.saveValidationMessage())

        assertFalse(valid.copy(title = "").canSave)
        assertEquals("请输入验证器密钥", valid.copy(secret = "  ").credentialValidationMessage())
        assertEquals("otp:period", valid.copy(period = "0").credentialValidationMessage())
        for (digits in listOf(4, 6, 9, 10)) {
            val draft = valid.copy(digits = digits.toString(), period = "301")
            val stored = draft.toItem(null, { "synthetic" }).authenticator!!
            assertEquals(stored, draft.previewData(VaultAuthenticatorData("")))
            assertEquals(digits, stored.digits)
            assertEquals(301, stored.period)
        }
        assertEquals("otp:digits", valid.copy(digits = "11").credentialValidationMessage())
        assertEquals(
            "mOTP PIN 必须是 4 位数字",
            valid.copy(otpType = VaultOtpType.MOTP, secret = "mobile-secret", pin = "12").credentialValidationMessage(),
        )
    }

    @Test
    fun newDraftUsesRequestedSortOrderAndSteamSharedSecret() {
        val draft = AuthenticatorEditorDraft.from(null, VaultOtpType.STEAM).copy(
            title = "Steam",
            secret = "",
            steamSharedSecretBase64 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
        )

        val saved = draft.toItem(existing = null, createId = { "steam-1" }, newSortOrder = 12)

        assertEquals("steam-1", saved.id)
        assertEquals(12, saved.sortOrder)
        assertEquals(VaultOtpType.STEAM, saved.authenticator?.otpType)
        assertEquals("steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", saved.authenticator?.secret)
        assertEquals(5, saved.authenticator?.digits)
        assertEquals(30, saved.authenticator?.period)
    }
    @Test
    fun undecodableNumericSecretCanBeKeptWhileUnsupportedTypesStayBlocked() {
        val draft = AuthenticatorEditorDraft.from(null, null).copy(title = "OTP", secret = " --- ")
        val saved = requireNotNull(draft.toItem(null, { "synthetic" }).authenticator)
        assertEquals("---", saved.secret)
        assertEquals("", generateVaultOtp(saved, 59))
        assertFalse(draft.copy(otpType = VaultOtpType.YANDEX, secret = "JBSWY3DPEHPK3PXP").canSave)
        assertFalse(draft.copy(otpType = VaultOtpType.STEAM, steamSharedSecretBase64 = "c2VjcmV0").canSave)
    }

    @Test
    fun mobileOtpDraftUsesFixedPeriodAndDigits() {
        val draft = AuthenticatorEditorDraft.from(null, VaultOtpType.MOTP).copy(
            title = "mOTP", secret = "0123456789abcdef", pin = "1234", period = "60", digits = "8",
        )
        val data = draft.toItem(null, { "motp" }).authenticator
        assertEquals(10, data?.period)
        assertEquals(6, data?.digits)
    }
}
