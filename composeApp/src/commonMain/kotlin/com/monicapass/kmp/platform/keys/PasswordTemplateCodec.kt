package com.monicapass.kmp.platform.keys

import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultCustomField
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Exact original ApiKeyEntryFields/GpgEntryFields field names and chunk representation. */
internal object PasswordTemplateCodec {
    const val API_KEY = "API_KEY"
    const val GPG_KEY = "GPG_KEY"
    private const val API_MARKER = "monica_api_key_type"
    private const val API_URL = "monica_api_key_url"
    private const val API_ENVIRONMENT = "monica_api_key_environment"
    private const val API_SCOPES = "monica_api_key_scopes"
    private val apiNames = setOf(API_MARKER, API_URL, API_ENVIRONMENT, API_SCOPES)
    private const val GPG_MARKER = "monica_gpg_type"
    private const val GPG_PUBLIC = "monica_gpg_public_"
    private const val GPG_FINGERPRINT = "monica_gpg_fingerprint"
    private const val GPG_USER_ID = "monica_gpg_user_id"
    private const val GPG_ENCODING = "monica_gpg_encoding"

    fun owns(name: String): Boolean = name in apiNames || name in setOf(GPG_MARKER, GPG_FINGERPRINT, GPG_USER_ID, GPG_ENCODING) || name.startsWith(GPG_PUBLIC)

    fun type(draft: PasswordEntryDraft): String = when {
        draft.customFields.any { it.title == GPG_MARKER && it.value == GPG_KEY } -> GPG_KEY
        draft.customFields.any { it.title == API_MARKER && it.value == API_KEY } -> API_KEY
        else -> draft.loginType
    }

    fun apiFields(draft: PasswordEntryDraft): Map<String, String> {
        val fields = uniqueFields(draft.customFields)
        return mapOf(
            "key" to draft.password,
            "url" to fields[API_URL].orEmpty(),
            "environment" to fields[API_ENVIRONMENT].orEmpty(),
            "scopes" to fields[API_SCOPES].orEmpty(),
        )
    }

    fun withApiFields(draft: PasswordEntryDraft, values: Map<String, String>): PasswordEntryDraft {
        val fields = linkedMapOf(API_MARKER to API_KEY, API_URL to values.getValue("url"))
        values["environment"]?.takeIf(String::isNotBlank)?.let { fields[API_ENVIRONMENT] = it }
        values["scopes"]?.takeIf(String::isNotBlank)?.let { fields[API_SCOPES] = it }
        return draft.copy(loginType = API_KEY, password = values.getValue("key"),
            customFields = replaceKnown(draft.customFields, fields, apiNames))
    }

    fun apiUrl(draft: PasswordEntryDraft): String = uniqueFields(draft.customFields)[API_URL].orEmpty()

    fun withApiUrl(draft: PasswordEntryDraft, value: String): PasswordEntryDraft = draft.copy(
        loginType = API_KEY,
        customFields = replaceKnown(draft.customFields, mapOf(API_MARKER to API_KEY, API_URL to value), setOf(API_MARKER, API_URL)),
    )

    @OptIn(ExperimentalEncodingApi::class)
    fun gpgFields(draft: PasswordEntryDraft): Map<String, String> {
        val fields = uniqueFields(draft.customFields)
        val chunks = fields.filterKeys { it.startsWith(GPG_PUBLIC) }.toSortedMap()
        val public = if (chunks.isEmpty()) "" else {
            require(chunks.isNotEmpty() && chunks.size <= 700)
            chunks.keys.forEachIndexed { index, name -> require(name == GPG_PUBLIC + index.toString().padStart(4, '0')) }
            val encoded = chunks.values.joinToString("")
            require(encoded.length <= (1024 * 1024 + 2) / 3 * 4)
            val bytes = when (fields[GPG_ENCODING]) {
                "base64" -> Base64.Default.decode(encoded)
                null -> encoded.encodeToByteArray()
                else -> error("Unsupported GPG encoding")
            }
            require(bytes.size <= 1024 * 1024)
            bytes.decodeToString(throwOnInvalidSequence = true)
        }
        return mapOf("publicKey" to public, "privateKey" to draft.password,
            "fingerprint" to fields[GPG_FINGERPRINT].orEmpty(), "userId" to fields[GPG_USER_ID].orEmpty())
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun withGpgFields(draft: PasswordEntryDraft, values: Map<String, String>): PasswordEntryDraft {
        val publicBytes = values["publicKey"].orEmpty().encodeToByteArray()
        require(publicBytes.size <= 1024 * 1024)
        val fields = linkedMapOf(GPG_MARKER to GPG_KEY, GPG_FINGERPRINT to values["fingerprint"].orEmpty(),
            GPG_USER_ID to values["userId"].orEmpty(), GPG_ENCODING to "base64")
        Base64.Default.encode(publicBytes).chunked(2000).forEachIndexed { index, chunk -> fields[GPG_PUBLIC + index.toString().padStart(4, '0')] = chunk }
        return draft.copy(loginType = GPG_KEY, password = values["privateKey"].orEmpty(),
            customFields = replaceKnown(draft.customFields, fields, draft.customFields.filter { owns(it.title) && it.title.startsWith("monica_gpg_") }.mapTo(hashSetOf(), VaultCustomField::title)))
    }

    private fun uniqueFields(fields: List<VaultCustomField>): Map<String, String> {
        fields.filter { owns(it.title) }.groupBy(VaultCustomField::title).values.forEach { copies ->
            require(copies.map(VaultCustomField::value).distinct().size <= 1) { "Conflicting template fields must be retained" }
        }
        return fields.associate { it.title to it.value }
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun replaceKnown(fields: List<VaultCustomField>, values: Map<String, String>, names: Set<String>): List<VaultCustomField> {
        uniqueFields(fields)
        return fields.filterNot { it.title in names || it.title in values } + values.map { (name, value) ->
            fields.firstOrNull { it.title == name }?.copy(value = value)
                ?: VaultCustomField(Uuid.random().toString(), name, value)
        }
    }
}
