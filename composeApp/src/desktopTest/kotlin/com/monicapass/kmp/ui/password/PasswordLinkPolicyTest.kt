package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlin.test.*

class PasswordLinkPolicyTest {
    private val entry = VaultEntry("first", "Example", "alice", "synthetic")
    private val key = VaultPasskey("key", "credential", "example.invalid", "Example", "user", "alice", "Alice",
        publicKey = "public", privateKeyReference = "reference", boundPasswordId = entry.id)

    @Test fun legacyFieldsStayEditableAndSimilarUserFieldsRemainVisible() {
        val metadata = listOf(VaultCustomField("1", "MonicaId", "0"), VaultCustomField("2", "MonicaLocalId", "35"),
            VaultCustomField("3", "LoginType", "PASSWORD"), VaultCustomField("4", "MonicaLoginType", "SSO"))
        val userFields = listOf(VaultCustomField("5", "MonicaId", "office"), VaultCustomField("6", "MonicaLocalId", "-1"),
            VaultCustomField("7", "LoginType", "phone"), VaultCustomField("8", "MyLoginType", "SSO"))
        val editable = editablePasswordCustomFields(metadata + userFields)
        assertEquals(metadata + userFields, editable)
        assertEquals(userFields, editable.filterNot { it.isLegacyPasswordMetadata() })
    }

    @Test fun contactValuesFollowAndroidSeparatorsAndPhoneGrouping() {
        assertEquals(listOf("a@example.invalid", "b@example.invalid"), passwordContactValues("a@example.invalid|| b@example.invalid |"))
        assertEquals("138 0000 0000", formatPasswordPhone("138-0000-0000"))
        assertEquals("+1 555 555 5555", formatPasswordPhone("+1 555 555 5555"))
    }

    @Test fun onlyExplicitBindingsNavigateEvenWhenAccountAndSiteAreIdentical() {
        val other = entry.copy(id = "second", passkeyBindings = """[{"rpId":"example.invalid","userName":"alice"}]""")
        val keepass = key.copy(id = "keepass", boundPasswordId = other.id, passkeyMode = VaultPasskey.MODE_KEEPASS)
        val unrelated = key.copy(id = "wrong", boundPasswordId = "third")
        val rows = passwordPasskeyRows(listOf(entry, other), listOf(keepass, unrelated, key))
        assertEquals(listOf("key", "keepass"), rows.map { it.id })
        assertFalse(rows.first().keepass)
        assertTrue(rows.last().keepass)
        assertEquals(listOf(PasswordPasskeyRow(null, "example.invalid · alice")), passwordPasskeyRows(listOf(other), listOf(key)))
        assertTrue(passwordPasskeyRows(listOf(other.copy(passkeyBindings = "[invalid")), listOf(key)).isEmpty())
        val stale = other.copy(passkeyBindings = """[{"credentialId":"credential","rpId":"example.invalid"}]""")
        assertTrue(passwordPasskeyRows(listOf(stale), listOf(key)).isEmpty())
    }

    @Test fun websiteHintsUseAdditionalRulesButNeverExpandProtectedMetadata() {
        val rules = PasswordUrlRules.encode(listOf(PasswordUrlRules.Rule("https://example.invalid", PasswordUrlRules.Mode.HOST)))
        val field = VaultCustomField("rule", PasswordUrlRules.FIELD, rules)
        assertEquals("https://example.invalid", passwordDetailUrls(entry.copy(customFields = listOf(field))).rows.single().url)
        assertTrue(passwordDetailUrls(entry.copy(customFields = listOf(field.copy(isProtected = true)))).rows.isEmpty())
    }

    @Test fun signinDirectoryChecksCompleteHostLabelsAndHttpAuthorities() {
        val domains = setOf("example.invalid")
        assertEquals("accounts.example.invalid", passkeySigninHost("https://Accounts.Example.Invalid:443/login", domains))
        assertEquals("example.invalid", passkeySigninHost("example.invalid/path", domains))
        listOf("notexample.invalid", "example.invalid.example.org", "https://example.invalid:443:1", "https://example.invalid:bad",
            "https://example.invalid@other.invalid", "https://.example.invalid", "file://example.invalid", "https://example.invalid:65536")
            .forEach { assertNull(passkeySigninHost(it, domains), it) }
    }

    @Test fun cardUsesOnlyAnUnambiguousActiveBindingAndPrefersItsOwnOtp() {
        val data = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", digits = 8, period = 45, boundPasswordId = entry.id)
        val item = VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "Code", authenticator = data)
        val others = listOf(item.copy(id = "deleted", isDeleted = true), item.copy(id = "archived", isArchived = true),
            item.copy(id = "orphan", authenticator = data.copy(boundPasswordId = null)))
        val valid = passwordCardAuthenticators(others + item)
        assertEquals(setOf(entry.id), valid.keys)
        assertEquals(generateVaultOtp(data, 59), entry.authenticatorCardCode(59, valid[entry.id]))
        assertEquals(6, entry.copy(authenticatorKey = data.secret).authenticatorCardCode(59, data)?.length)
        assertTrue(passwordCardAuthenticators(listOf(item, item.copy(id = "other"), item.copy(id = "third"))).isEmpty())
    }
}
