package com.monicapass.kmp.ui.icons

import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.toEntry
import kotlin.test.*

class BrandIconCatalogTest {
    @Test fun inventorySearchAndDarkVariantsKeepSourceIdentity() {
        assertEquals(837, BrandIconCatalog.options.size)
        assertEquals(BrandIconCatalog.options.size, BrandIconCatalog.slugs.size)
        assertEquals("github", BrandIconCatalog.search("  GitHub ").single().slug)
        assertTrue(BrandIconCatalog.search("zz-no-such-brand-zz").isEmpty())
        assertEquals("files/stratum_icons/icons/github.png", BrandIconCatalog.assetPath("GitHub", false))
        assertEquals("files/stratum_icons/icons/github_dark.png", BrandIconCatalog.assetPath("github", true))
        assertEquals("files/stratum_icons/extraicons/googlecloud.png", BrandIconCatalog.assetPath("googlecloud", false))
        assertNull(BrandIconCatalog.assetPath("../../github", false))
        assertNull(BrandIconCatalog.assetPath("future-brand", false))
    }

    @Test fun realWebsiteDoesNotBorrowUnrelatedTitleOrLinkedAppBrand() {
        assertNull(resolveAutomaticBrandIcon("https://linux.do", "GitHub", "com.github.android"))
        assertNull(resolveAutomaticBrandIcon("https://[::1]:443/", "GitHub", "com.github.android"))
        assertEquals("github", resolveAutomaticBrandIcon("https://accounts.github.com/login", "Google", "com.google.android"))
        assertEquals("github", resolveAutomaticBrandIcon("", "Unlabelled", "com.github.android"))
        assertEquals("github", resolveAutomaticBrandIcon("android://com.github.android"))
    }

    @Test fun domainAliasesAndPublicSuffixesFollowAndroidPrecedence() {
        assertEquals("steam", resolveAutomaticBrandIcon("https://store.steampowered.com"))
        // Android tries the exact domain token before its legacy alias.
        assertEquals("x", resolveAutomaticBrandIcon("https://x.com"))
        assertEquals("twitter", resolveAutomaticBrandIcon("https://x.com", availableSlugs = setOf("twitter")))
        assertEquals("microsoft", resolveAutomaticBrandIcon("https://login.live.com"))
        assertEquals("github", resolveAutomaticBrandIcon("github.co.uk/path"))
        assertEquals("google", resolveAutomaticBrandIcon("https://github@google.com:443/"))
        assertNull(resolveAutomaticBrandIcon("https://google.example.invalid", availableSlugs = setOf("github")))
    }

    @Test fun explicitAndUnknownReferencesNeverFallBackToAnotherBrandOrMutateMetadata() {
        assertEquals("google", resolveEntryIcon("SIMPLE_ICON", "google", "https://github.com").brand)
        val unknown = resolveEntryIcon("SIMPLE_ICON", "future-brand", "https://github.com")
        assertTrue(unknown.explicit); assertNull(unknown.brand)
        assertEquals("🔑", resolveEntryIcon("EMOJI", "🔑", "https://github.com").emoji)
        assertNull(resolveEntryIcon("UPLOADED", "private-file.png", "https://github.com").brand)
        assertEquals("github", resolveEntryIcon("NONE", null, "https://github.com").brand)
    }

    @Test fun unchangedUnknownValuePreservesTimestampWhileTypeOnlyChangeUpdatesIt() {
        val entry = VaultEntry("id", "Unknown", "", "", customIconType = "FUTURE_TYPE", customIconValue = "future", customIconUpdatedAt = 77)
        val draft = PasswordEntryDraft.fromEntry(entry)
        val unchanged = draft.copy(title = "New title").toEntry(entry, 100) { error("No new ID") }
        assertEquals("FUTURE_TYPE", unchanged.customIconType)
        assertEquals("future", unchanged.customIconValue)
        assertEquals(77L, unchanged.customIconUpdatedAt)
        val changed = draft.copy(customIconType = "SIMPLE_ICON").toEntry(entry, 101) { error("No new ID") }
        assertEquals(101L, changed.customIconUpdatedAt)
        assertEquals(102L, draft.copy(customIconType = "NONE", customIconValue = null).toEntry(entry, 102) { "unused" }.customIconUpdatedAt)
    }
}
