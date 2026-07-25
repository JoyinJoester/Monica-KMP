package com.monicapass.kmp.platform

import java.net.URI

sealed interface DesktopLaunchRequest {
    data object Normal : DesktopLaunchRequest
    data object Startup : DesktopLaunchRequest
    data class OpenProtocol(val uri: String) : DesktopLaunchRequest

    companion object {
        fun parse(args: Array<String>): DesktopLaunchRequest {
            if ("--startup" in args) return Startup
            val raw = args.firstOrNull { it.startsWith("monica-kmp://", ignoreCase = true) }
                ?: return Normal
            require(raw.length <= MAX_URI_LENGTH) { "Monica protocol URI is too long" }
            val uri = runCatching { URI(raw) }.getOrElse {
                throw IllegalArgumentException("Invalid Monica protocol URI")
            }
            require(uri.scheme.equals("monica-kmp", ignoreCase = true)) { "Unsupported Monica protocol" }
            require(uri.userInfo == null && uri.fragment == null) { "Unsafe Monica protocol URI" }
            require(uri.host.isNullOrBlank() || uri.host in ALLOWED_HOSTS) { "Unsupported Monica protocol target" }
            return OpenProtocol(raw)
        }

        private const val MAX_URI_LENGTH = 2_048
        private val ALLOWED_HOSTS = setOf("open", "settings", "vault")
    }
}
