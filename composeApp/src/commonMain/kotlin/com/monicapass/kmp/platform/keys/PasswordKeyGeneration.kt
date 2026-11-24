package com.monicapass.kmp.platform.keys

internal data class PasswordGpgRequest(
    val name: String, val email: String = "", val bits: Int = 3072, val validDays: Int = 365,
    val passphrase: String = "",
) { override fun toString() = "PasswordGpgRequest(redacted)" }

internal expect suspend fun generatePasswordSshKey(algorithm: String, bits: Int, comment: String): Map<String, String>
internal expect suspend fun generatePasswordGpgKey(request: PasswordGpgRequest): Map<String, String>
internal expect suspend fun parsePasswordGpgKey(text: String): Map<String, String>
