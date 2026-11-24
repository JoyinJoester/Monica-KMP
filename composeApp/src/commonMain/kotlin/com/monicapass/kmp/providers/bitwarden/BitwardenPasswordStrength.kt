package com.monicapass.kmp.providers.bitwarden

expect suspend fun bitwardenNewPasswordAllowed(password: String): Boolean
