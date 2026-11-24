package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.vault.SecureVaultService

/** Registered desktop configuration only. Never borrow an Android client or a synthetic default. */
class DesktopCloudGateway(
    private val vault: SecureVaultService,
    configurations: List<CloudOAuthConfiguration>,
) : CloudGateway {
    override val available = true
    private val configurations = configurations.associateBy { it.provider }.also { require(it.size == configurations.size) }
    override fun configured(provider: CloudProvider) = provider in configurations

    private fun oauth(provider: CloudProvider, expected: SavedCloudAccount? = null): DesktopCloudOAuth {
        val config = configurations[provider] ?: throw CloudAuthException(CloudAuthFailure.CONFIGURATION)
        if (expected != null && (expected.provider != provider || expected.clientId != config.clientId)) throw CloudAuthException(CloudAuthFailure.CONFIGURATION)
        return DesktopCloudOAuth(config)
    }

    override suspend fun signIn(provider: CloudProvider, expected: SavedCloudAccount?): SavedCloudAccount = oauth(provider, expected).signIn(expected?.accountId)

    override fun drive(account: SavedCloudAccount): CloudDrive {
        val access = DesktopCloudTokenAccess(vault, account.identity, { oauth(account.provider, it).refresh(it) })
        return DesktopCloudDrive(account.provider, access)
    }

    override fun toString() = "DesktopCloudGateway(<redacted>)"

    companion object {
        fun fromEnvironment(vault: SecureVaultService): DesktopCloudGateway = fromLookup(vault, System::getenv)

        internal fun fromLookup(vault: SecureVaultService, lookup: (String) -> String?): DesktopCloudGateway {
            val values = buildList {
                for (provider in CloudProvider.entries) {
                    val key = if (provider == CloudProvider.ONEDRIVE) "MONICA_ONEDRIVE_DESKTOP_CLIENT_ID" else "MONICA_GOOGLE_DESKTOP_CLIENT_ID"
                    val id = lookup(key)?.takeIf { it.isNotBlank() } ?: continue
                    try {
                        add(CloudOAuthConfiguration(provider, id, if (provider == CloudProvider.GOOGLE_DRIVE) lookup("MONICA_GOOGLE_DESKTOP_CLIENT_SECRET")?.takeIf { it.isNotBlank() } else null))
                    } catch (_: CloudAuthException) { /* Invalid configuration stays unavailable; never expose its value. */ }
                }
            }
            return DesktopCloudGateway(vault, values)
        }
    }
}
