package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class PasskeyDiagnosticsTest {
    @Test
    fun reportsValidAndOrphanedBindingsSeparately() {
        val entries = listOf(VaultEntry("password-1", "Example", "user", "secret"))
        val passkeys = listOf(
            passkey("one", "password-1", backedUp = true),
            passkey("two", "missing-password", mode = "REFERENCE"),
        )

        val report = analyzePasskeys(passkeys, entries)

        assertEquals(2, report.total)
        assertEquals(2, report.completeMetadata)
        assertEquals(2, report.platformKeyReferences)
        assertEquals(1, report.boundPasswords)
        assertEquals(1, report.orphanedBindings)
        assertEquals(1, report.backedUp)
        assertEquals(1, report.referencesOnly)
    }

    private fun passkey(
        id: String,
        boundPasswordId: String?,
        backedUp: Boolean = false,
        mode: String = VaultPasskey.MODE_LEGACY,
    ) = VaultPasskey(
        id = id,
        credentialId = "credential-$id",
        rpId = "example.com",
        rpName = "Example",
        userId = "user-$id",
        userName = "user@example.com",
        userDisplayName = "Example User",
        publicKey = "public-$id",
        privateKeyReference = "platform:$id",
        boundPasswordId = boundPasswordId,
        isBackedUp = backedUp,
        passkeyMode = mode,
    )
}
