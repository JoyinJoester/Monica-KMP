package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.vault.JvmVaultCrypto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MdbxMigrationBundleCodecTest {
    private val codec = MdbxMigrationBundleCodec(JvmVaultCrypto(defaultKdfIterations = 100_000))

    @Test
    fun `authenticated MDBX bundle decodes through provider codec`() {
        val snapshot = MdbxProviderCodec.encode(
            data = PortableVaultData(
                exportedAtEpochMillis = 1,
                entries = listOf(
                    VaultEntry(
                        id = "password-1",
                        title = "Example",
                        username = "alice",
                        password = "secret",
                    ),
                ),
                secureItems = listOf(
                    VaultSecureItem(
                        id = "note-1",
                        itemType = VaultSecureItemType.NOTE,
                        title = "Memo",
                        note = VaultNoteData("private"),
                    ),
                ),
            ),
            databaseId = 42,
        )

        val encoded = codec.encode(snapshot, "mdbx-password")
        val decoded = codec.decode(encoded, "mdbx-password", importedAtEpochMillis = 2)

        assertTrue(codec.isMdbxBundle(encoded))
        assertEquals("secret", decoded.data.entries.single().password)
        assertEquals("private", decoded.data.secureItems.single().note?.content)
        assertEquals(42, decoded.data.entries.single().mdbxDatabaseId)
    }

    @Test
    fun `authenticated MDBX bundle rejects wrong password and tampering`() {
        val snapshot = MdbxDecryptedSnapshot(
            databaseId = 9,
            entries = listOf(
                MdbxDecryptedEntryRecord(
                    entryId = "password:1",
                    entryType = "login",
                    title = "Example",
                    payloadJson = """{"kind":"password","monica_id":"1","password_plain":"secret"}""",
                ),
            ),
        )
        val encoded = codec.encode(snapshot, "mdbx-password")
        val tampered = encoded.copyOf().also { it[it.lastIndex] = (it.last() xor 1) }

        assertFailsWith<MonicaMigrationAuthenticationException> {
            codec.decode(encoded, "wrong", 2)
        }
        assertFailsWith<MonicaMigrationAuthenticationException> {
            codec.decode(tampered, "mdbx-password", 2)
        }
    }

    @Test
    fun `MDBX draft snapshots cannot be packaged as migration bundles`() {
        val draft = MdbxDecryptedSnapshot(
            formatVersion = MdbxDecryptedSnapshot.LEGACY_DRAFT_VERSION,
            databaseId = 1,
        )

        assertFailsWith<IllegalArgumentException> {
            codec.encode(draft, "password")
        }
    }

    private infix fun Byte.xor(other: Int): Byte = (toInt() xor other).toByte()
}
