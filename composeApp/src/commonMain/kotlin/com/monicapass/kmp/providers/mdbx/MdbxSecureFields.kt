package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.providers.StrictVaultJson
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

/** UI projections of Android's native secure item_data. Patch individual scalars into the original envelope. */
internal object MdbxSecureFields {
    data class Field(val key: String, val label: StringResource, val secret: Boolean = false)
    private class Type(val kind: String, val fields: List<Field>)
    private const val NOTES = "#notes"
    private val notes = Field(NOTES, Res.string.providers_notes)
    private val types = mapOf(
        "note" to Type("note", listOf(
            Field("content", Res.string.note_content))),
        "totp" to Type("totp", listOf(
            Field("issuer", Res.string.issuer),
            Field("accountName", Res.string.account_name),
            Field("secret", Res.string.secret_key_required, true))),
        "card" to Type("bank_card", listOf(
            Field("cardNumber", Res.string.card_number, true),
            Field("cardholderName", Res.string.cardholder_name),
            Field("expiryMonth", Res.string.providers_expiry_month),
            Field("expiryYear", Res.string.providers_expiry_year),
            Field("cvv", Res.string.cvv, true),
            Field("pin", Res.string.pin_code, true),
            Field("bankName", Res.string.bank_name),
            Field("nickname", Res.string.bank_card_nickname_label),
            Field("iban", Res.string.payment_account_iban, true),
            Field("swiftBic", Res.string.payment_account_swift_bic),
            Field("routingNumber", Res.string.bank_card_routing_number_label))),
        "document-ref" to Type("document", listOf(
            Field("documentNumber", Res.string.document_number, true),
            Field("fullName", Res.string.full_name),
            Field("issuedDate", Res.string.issued_date),
            Field("expiryDate", Res.string.expiry_date_label),
            Field("issuedBy", Res.string.issued_by),
            Field("email", Res.string.email),
            Field("phone", Res.string.phone))),
        "billing-address" to Type("billing_address", listOf(
            Field("fullName", Res.string.full_name),
            Field("streetAddress", Res.string.street_address),
            Field("city", Res.string.city),
            Field("stateProvince", Res.string.state_province),
            Field("postalCode", Res.string.postal_code),
            Field("country", Res.string.country),
            Field("phone", Res.string.phone),
            Field("email", Res.string.email))),
        "payment-account" to Type("payment_account", listOf(
            Field("provider", Res.string.payment_account_provider),
            Field("accountName", Res.string.account_name),
            Field("accountHolderName", Res.string.payment_account_holder),
            Field("email", Res.string.email),
            Field("phone", Res.string.phone),
            Field("username", Res.string.providers_account),
            Field("accountId", Res.string.payment_account_id, true),
            Field("maskedAccountNumber", Res.string.payment_account_masked_number),
            Field("linkedCardLast4", Res.string.payment_account_linked_card_last4),
            Field("routingNumber", Res.string.bank_card_routing_number_label),
            Field("iban", Res.string.payment_account_iban, true),
            Field("swiftBic", Res.string.payment_account_swift_bic),
            Field("website", Res.string.providers_url)))
    )
    val supportedTypes get() = types.keys
    fun seed(type: String, folder: String): MdbxDetail {
        val model = requireNotNull(types[type])
        val inner = buildJsonObject {
            for (key in required[type].orEmpty()) put(key, if (key == "documentType") "OTHER" else "")
        }
        val payload = buildJsonObject { put("kind", model.kind); put("item_data", inner.toString()) }
        return MdbxDetail(MdbxItem("", folder, type, "", 1u, false), payload.toString())
    }
    private val required = mapOf("note" to setOf("content"), "card" to setOf("cardNumber", "cardholderName", "expiryMonth", "expiryYear"),
        "document-ref" to setOf("documentType", "documentNumber", "fullName"), "totp" to setOf("secret"))
    private val enums = mapOf("cardType" to setOf("CREDIT", "DEBIT", "PREPAID"),
        "otpType" to setOf("TOTP", "HOTP", "MOTP", "YANDEX", "STEAM"),
        "documentType" to setOf("ID_CARD", "PASSPORT", "DRIVER_LICENSE", "SOCIAL_SECURITY", "OTHER"))
    class Draft internal constructor(val fields: List<Field>, val values: Map<String, String>,
        private val root: JsonObject, private val item: JsonObject, private val rawNote: Boolean, private val rootFields: Boolean = false) {
        fun encode(edited: Map<String, String>): String {
            require(edited.keys == values.keys)
            val changed = edited.filter { (k, v) -> values[k] != v }
            if (changed.isEmpty()) return root.toString()
            if (rootFields) return JsonObject(root + changed.mapValues { JsonPrimitive(it.value) }).toString()
            val envelope = root.toMutableMap()
            changed[NOTES]?.let { envelope["notes"] = JsonPrimitive(it) }
            val inner = changed - NOTES
            if (inner.isNotEmpty()) {
                val patched = JsonObject(item + inner.mapValues { JsonPrimitive(it.value) })
                envelope["item_data"] = JsonPrimitive(if (rawNote) patched.getValue("content").jsonPrimitive.content else patched.toString())
            }
            return JsonObject(envelope).toString()
        }
        override fun toString() = "MdbxSecureDraft(<redacted>)"
    }
    fun read(detail: MdbxDetail): Draft? = runCatching {
        if (detail.item.type == "passkey") {
            require(detail.item.schema == 1u && !detail.item.deleted)
            val root = StrictVaultJson.parseObject(detail.payload, 1024 * 1024)
            require(root["kind"] in setOf(null, JsonPrimitive("passkey")) && "schema" !in root &&
                listOf("bitwarden_mode", "keepass_mode", "bitwardenMode", "keepassMode").all { root[it] in setOf(null, JsonPrimitive(false)) })
            require(listOf("rp_id", "credential_id").all { (root[it] as? JsonPrimitive)?.let { it.isString && it.content.isNotBlank() } == true })
            val fields = listOf(Field("rp_name", Res.string.passkey_rp_id), Field("user_name", Res.string.passkey_username),
                Field("user_display_name", Res.string.full_name), Field("notes", Res.string.providers_notes))
            val values = fields.associate { f ->
                val v = root[f.key]; require(v == null || v is JsonPrimitive && v.isString)
                f.key to (v as? JsonPrimitive)?.content.orEmpty()
            }
            return Draft(fields, values, root, root, false, true)
        }
        val type = types[detail.item.type] ?: return null
        require(detail.item.schema == 1u && !detail.item.deleted)
        val root = StrictVaultJson.parseObject(detail.payload, 1024 * 1024)
        require("schema" !in root && root["kind"] in setOf(null, JsonPrimitive(type.kind)))
        require(listOf("bitwarden_mode", "keepass_mode", "bitwardenMode", "keepassMode").all { root[it] in setOf(null, JsonPrimitive(false)) })
        val stored = root["item_data"] as? JsonPrimitive ?: return null
        require(stored.isString)
        val rawNote = detail.item.type == "note" && !stored.content.trimStart().startsWith("{")
        val data = if (rawNote) buildJsonObject { put("content", stored.content) } else StrictVaultJson.parseObject(stored.content, 1024 * 1024)
        require("schema" !in data && required[detail.item.type].orEmpty().all(data::containsKey))
        enums.forEach { (key, allowed) -> data[key]?.let { require(it is JsonPrimitive && it.isString && it.content in allowed) } }
        val fields = type.fields + notes
        val values = fields.associate { field ->
            val entry = if (field.key == NOTES) root["notes"] else data[field.key]
            require(entry == null || entry is JsonPrimitive && entry.isString)
            field.key to (entry as? JsonPrimitive)?.content.orEmpty()
        }
        Draft(fields, values, root, data, rawNote)
    }.getOrNull()
}

internal fun knownMdbxType(type: String?) = type in MdbxSecureFields.supportedTypes ||
    type in setOf("api-token", "login", "steam-mafile", "passkey")
internal fun MdbxItem.knownSchema() = schema == 1u && knownMdbxType(type)
internal fun MdbxDetail.editablePayload(): Boolean = when (item.type) {
    "login" -> runCatching { MdbxLoginPayload.decode(this) }.isSuccess
    "steam-mafile" -> runCatching { MdbxSteamPayload.decode(this) }.isSuccess
    "api-token" -> item.schema == 1u && !item.deleted && MdbxApiTokenPayload.decode(payload) != null
    else -> MdbxSecureFields.read(this) != null
}
