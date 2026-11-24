package com.monicapass.kmp.providers.bitwarden

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun bitwardenPasswordStrong(password: String) = password.length in 12..4096 && com.nulabinc.zxcvbn.Zxcvbn().measure(password).score >= 3
actual suspend fun bitwardenNewPasswordAllowed(password: String): Boolean = withContext(Dispatchers.Default) { bitwardenPasswordStrong(password) }
