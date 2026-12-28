package com.monicapass.kmp.browser

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.password.parsePasswordCardAuthenticator
import kotlinx.serialization.json.*

/** Only the isolated extension can initiate these operations. Never log the proposed password. */
internal sealed class BrowserLoginAction {
    enum class Fill(val fields: List<String>) {
        LOGIN(listOf("username", "password")), USERNAME(listOf("username")),
        PASSWORD(listOf("password")), OTP(listOf("otp"))
    }
    class Read(val mode: Fill) : BrowserLoginAction()
    class Save(val username: String?, val password: String) : BrowserLoginAction() {
        init {
            require(username == null || username.isNotBlank() && username.length <= 4096 && username.none { it.isISOControl() })
            require(password.length in 1..4096 && '\u0000' !in password)
        }
    }

    companion object {
        private val fieldId = Regex("[A-Za-z0-9_-]{16,128}")
        fun decode(operation: String, options: JsonObject): BrowserLoginAction {
            if (operation == "save_login") {
                require(options.keys == setOf("password") || options.keys == setOf("username", "password"))
                return Save(if ("username" in options) BrowserNativeProtocol.string(options, "username") else null,
                    BrowserNativeProtocol.string(options, "password"))
            }
            require(operation == "fill_login")
            val mode = Fill.entries.single { options["fields"] == JsonArray(it.fields.map(::JsonPrimitive)) }
            val keys = mode.fields.map { it + "Id" }
            require(options.keys == keys.toSet() + "fields")
            val ids = keys.map { BrowserNativeProtocol.string(options, it) }
            require(ids.all(fieldId::matches) && ids.distinct().size == ids.size)
            return Read(mode)
        }
    }
}

internal fun browserTotp(entry: VaultEntry, items: List<VaultSecureItem>): VaultAuthenticatorData? {
    val linked = items.filter { it.itemType == VaultSecureItemType.AUTHENTICATOR && !it.isDeleted && !it.isArchived &&
        it.keepassDatabaseId == null && it.bitwardenVaultId == null && it.mdbxDatabaseId == null &&
        it.authenticator?.boundPasswordId == entry.id }
    val data = if (entry.authenticatorKey.isNotBlank()) {
        if (linked.isNotEmpty()) return null
        parsePasswordCardAuthenticator(entry.authenticatorKey.trim())
    } else linked.singleOrNull()?.authenticator
    return data?.takeIf { it.otpType == VaultOtpType.TOTP && it.secret.isNotBlank() }
}
