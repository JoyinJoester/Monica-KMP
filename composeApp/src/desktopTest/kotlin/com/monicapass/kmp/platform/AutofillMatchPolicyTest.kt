package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutofillMatchPolicyTest {
    private val websiteEntry = VaultEntry("one", "Synthetic", "user", "secret", website = "https://example.com")

    @Test
    fun nativeAppCannotClaimWebsiteIdentityInItsViewTree() {
        assertFalse(AutofillMatchPolicy.matches(websiteEntry, "test.untrusted", "example.com", "https"))
        assertTrue(AutofillMatchPolicy.matches(websiteEntry.copy(appPackageName = "test.bound"), "test.bound", null, null))
        assertFalse(AutofillMatchPolicy.matches(websiteEntry, "", null, null))
    }

    @Test
    fun browserPackageBindingNeverMatchesAnUnrelatedOrMissingOrigin() {
        val bound = websiteEntry.copy(appPackageName = "com.android.chrome")
        assertFalse(AutofillMatchPolicy.matches(bound, "com.android.chrome", null, null))
        assertFalse(AutofillMatchPolicy.matches(bound, "com.android.chrome", "attacker.test", "https"))
        assertFalse(AutofillMatchPolicy.matches(bound, "com.android.chrome", "example.com", "http"))
        assertTrue(AutofillMatchPolicy.matches(bound, "com.android.chrome", "example.com", "https"))
    }

    @Test
    fun websiteMatchRequiresExactHostWithoutSuffixExpansionOrUrlConfusion() {
        assertTrue(AutofillMatchPolicy.matches(websiteEntry, "com.android.chrome", "EXAMPLE.COM", "https"))
        for (host in listOf("child.example.com", "example.com.attacker.test", "example.com@attacker.test", " example.com", "example.com.")) {
            assertFalse(AutofillMatchPolicy.matches(websiteEntry, "com.android.chrome", host, "https"), host)
        }
        val confused = websiteEntry.copy(website = "https://example.com@attacker.test")
        assertFalse(AutofillMatchPolicy.matches(confused, "com.android.chrome", "attacker.test", "https"))
        assertFalse(AutofillMatchPolicy.matches(websiteEntry.copy(isDeleted = true), "com.android.chrome", "example.com", "https"))
    }
}
