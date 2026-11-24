package com.monicapass.kmp.providers.cloud

import kotlinx.serialization.Serializable

/** Stored only inside the encrypted local snapshot; never UI preferences or diagnostics. */
@Serializable
data class SavedCloudLibrary(
    val key: CloudFileKey,
    val name: String,
    val description: String = "",
    val password: String? = null,
    val keyFileBase64: String? = null,
    val keyFileRequired: Boolean = false,
    val revision: Long = 0,
    val passwordRequired: Boolean = true,
) {
    init {
        require(name.isNotBlank() && name == name.trim() && name.length <= 255 && name.none { it < ' ' || it == '\u007f' })
        require(description.length <= 4096 && password.orEmpty().length <= 32_768 && revision >= 0)
        require(keyFileBase64 == null || keyFileRequired && keyFileBase64.length in 4..5_592_408 && keyFileBase64.matches(Regex("[A-Za-z0-9+/]+={0,2}")))
    }
    override fun toString() = "SavedCloudLibrary(<redacted>)"
}

data class CloudLibraryView(val key: CloudFileKey, val name: String, val description: String, val hasAccount: Boolean,
    val rememberedPassword: Boolean, val rememberedKeyFile: Boolean, val revision: Long) {
    override fun toString() = "CloudLibraryView(<redacted>)"
}

data class CloudLibraryOptions(val name: String, val description: String = "", val rememberPassword: Boolean = false, val keepKeyCopy: Boolean = false)

data class CloudLibraryOpen(val file: CloudFileMetadata, val library: CloudLibraryView, val needsPassword: Boolean, val needsKeyFile: Boolean) {
    override fun toString() = "CloudLibraryOpen(<redacted>)"
}
