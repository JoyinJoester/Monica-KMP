package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

class DesktopCloudGatewayTest {
    @Test fun malformedRegistrationCannotCrashStartupOrBorrowAnotherProvidersConfiguration() {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto())
        try {
            val values = mapOf("MONICA_ONEDRIVE_DESKTOP_CLIENT_ID" to "bad\r\nsecret", "MONICA_GOOGLE_DESKTOP_CLIENT_ID" to "valid-desktop-client", "MONICA_GOOGLE_DESKTOP_CLIENT_SECRET" to "bad\nsecret")
            val missing = DesktopCloudGateway.fromLookup(vault) { values[it] }
            assertTrue(missing.available); assertFalse(missing.configured(CloudProvider.ONEDRIVE)); assertFalse(missing.configured(CloudProvider.GOOGLE_DRIVE))
            val valid = DesktopCloudGateway.fromLookup(vault) { if (it == "MONICA_GOOGLE_DESKTOP_CLIENT_ID") "valid-desktop-client" else null }
            assertTrue(valid.configured(CloudProvider.GOOGLE_DRIVE)); assertFalse(valid.configured(CloudProvider.ONEDRIVE)); assertFalse(valid.toString().contains("valid-desktop"))
        } finally { runBlocking { vault.close() } }
    }
}
