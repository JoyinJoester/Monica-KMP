package com.monicapass.kmp.providers

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.providers.bitwarden.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ProviderSearchTest {
    @Test fun localCandidatesExcludeProviderProjectionsAndDeletedRows() {
        val local = VaultEntry("local", "Local", "alice", "secret", website = "https://example.test")
        assertTrue(searchableLocalEntry(local))
        assertFalse(searchableLocalEntry(local.copy(isDeleted = true)))
        assertFalse(searchableLocalEntry(local.copy(bitwardenVaultId = 7)))
        assertFalse(searchableLocalEntry(local.copy(keepassDatabaseId = 42)))
    }

    @Test fun sourceIdentitySeparatesClonedServersAndEntryIds() {
        val first = ProviderSearchResult(ProviderSearchKind.BITWARDEN, "server-a", "same-id", "r1", "A", "Title", "user", "")
        val second = first.copy(sourceId = "server-b")
        assertNotEquals(first.identity, second.identity)
        assertTrue(first.toString().contains("summary"))
    }

    @Test fun protectedAndDeletedBitwardenCiphersAreNeverOrdinaryCandidates() {
        fun cipher(reason: BitwardenVaultReadOnlyReason?, deleted: String? = null, reprompt: Int = 0) = BitwardenVaultCipher(
            "id", 1, "Title", "", null, false, reprompt, emptyMap(), emptyList(), emptyList(), emptyList(), "r", deleted, readOnlyReason = reason,
        )
        assertTrue(searchableBitwardenCipher(cipher(null)))
        assertFalse(searchableBitwardenCipher(cipher(BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED, reprompt = 1)))
        assertFalse(searchableBitwardenCipher(cipher(null, deleted = "now")))
        assertFalse(searchableBitwardenCipher(cipher(BitwardenVaultReadOnlyReason.UNREADABLE)))
    }

    @Test fun sourceRevisionChangesWhenSummaryChanges() = runTest {
        val first = VaultEntry("id", "Title", "alice", "secret", website = "https://example.test")
        val second = first.copy(title = "Changed")
        assertNotEquals(localSearchRevision(first), localSearchRevision(second))
        assertEquals(localSearchRevision(first), localSearchRevision(first))
    }

    @Test fun frozenBitwardenAccountsRequireReauthenticationBeforeSearch() {
        val account = BitwardenVaultAccount("id", "https://vault.test", "https://vault.test/identity", "https://vault.test/api", "a@test", "device", "token", vaultKeyBase64 = "key")
        val saved = SavedBitwardenConnection(account, BitwardenVaultSnapshot("id", account.vaultUrl, account.email, "{}", 1))
        assertTrue(searchableBitwardenAccount(saved))
        assertFalse(searchableBitwardenAccount(saved.copy(account = account.copy(requiresReauthentication = true))))
        assertFalse(searchableBitwardenAccount(saved.copy(account = account.copy(requiresReconciliation = true))))
    }
}
