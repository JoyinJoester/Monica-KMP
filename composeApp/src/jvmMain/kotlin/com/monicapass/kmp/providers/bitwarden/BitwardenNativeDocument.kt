package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.JvmBitwardenCrypto
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.exchange.bitwardenAlgorithm
import com.monicapass.kmp.exchange.bitwardenKey
import com.monicapass.kmp.send.JvmBitwardenCrypto.SymmetricKey
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import kotlinx.serialization.json.*

/** Canonicalize only known wire aliases. Unknown data is retained verbatim. */
internal object BitwardenNativeDocument {
    private val schemas = mapOf(
        "sync" to names("profile folders ciphers collections policies sends"),
        "profile" to names("id email key privateKey organizations securityStamp"),
        "organizations" to names("id key"),
        "cipher" to names("id object organizationId collectionIds edit viewPassword permissions organizationUseTotp folderId type name notes login card identity secureNote sshKey fields favorite reprompt key revisionDate creationDate archivedDate deletedDate attachments passwordHistory encryptedFor lastKnownRevisionDate data partialData encryptedByKeyId"),
        "login" to names("username password passwordRevisionDate totp uri uris fido2Credentials"),
        "fido2Credentials" to names("credentialId keyType keyAlgorithm keyCurve keyValue rpId rpName counter userHandle userName userDisplayName discoverable creationDate"),
        "uris" to names("uri match uriChecksum"),
        "fields" to names("name value type linkedId"),
        "card" to names("cardholderName brand number expMonth expYear code"),
        "identity" to names("title firstName middleName lastName address1 address2 address3 city state postalCode country company email phone ssn username passportNumber licenseNumber"),
        "sshKey" to names("privateKey publicKey keyFingerprint"),
        "secureNote" to names("type"),
        "passwordHistory" to names("password lastUsedDate"),
        "attachments" to names("id url fileName key size sizeName"),
        "folders" to names("id name revisionDate"),
        "permissions" to names("delete restore"),
    )
    private val responseOnly = setOf("id", "object", "revisionDate", "creationDate", "deletedDate", "edit", "viewPassword", "permissions", "organizationUseTotp", "encryptedFor")
    fun normalize(source: JsonObject, section: String): JsonObject {
        val schema = schemas[section].orEmpty()
        val output = linkedMapOf<String, JsonElement>()
        source.forEach { (name, value) ->
            val key = schema[name.lowercase()] ?: name
            require(key !in output) { "Ambiguous wire alias" }
            val child = if (section == "sync" && key == "ciphers") "cipher" else key
            output[key] = when {
                value is JsonObject && child in schemas -> normalize(value, child)
                value is JsonArray && child in schemas -> JsonArray(value.map { if (it is JsonObject) normalize(it, child) else it })
                else -> value
            }
        }
        if (section == "login" && !present(JsonObject(output), "uris") && present(JsonObject(output), "uri")) {
            output["uris"] = JsonArray(listOf(buildJsonObject { put("uri", output.getValue("uri")) }))
        }
        return JsonObject(output)
    }
    fun text(source: JsonObject, name: String): String? = source[name]?.let {
        if (it == JsonNull) null else (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
            ?: error("Invalid wire string")
    }
    fun int(source: JsonObject, name: String): Int? = source[name]?.let {
        if (it == JsonNull) null else (it as? JsonPrimitive)?.intOrNull ?: error("Invalid wire integer")
    }
    fun bool(source: JsonObject, name: String): Boolean? = source[name]?.let {
        if (it == JsonNull) null else (it as? JsonPrimitive)?.booleanOrNull ?: error("Invalid wire boolean")
    }
    fun present(source: JsonObject, name: String): Boolean = source[name] != null && source[name] != JsonNull
    fun revisionMatches(expected: String?, actual: String?): Boolean = !expected.isNullOrBlank() && !actual.isNullOrBlank() &&
        (expected == actual || runCatching { Instant.parse(expected) == Instant.parse(actual) }.getOrDefault(false))
    fun section(type: Int): String = when (type) { 1 -> "login"; 2 -> "secureNote"; 3 -> "card"; 4 -> "identity"; 5 -> "sshKey"; else -> error("Unsupported type") }
    fun valueNames(type: Int): Set<String> = when (type) {
        1 -> names("username password totp").values.toSet()
        2 -> emptySet()
        3 -> schemas.getValue("card").values.toSet()
        4 -> schemas.getValue("identity").values.toSet()
        5 -> schemas.getValue("sshKey").values.toSet()
        else -> emptySet()
    }

    fun organizationKeys(profile: JsonObject, userKey: SymmetricKey): Map<String, SymmetricKey> {
        val organizations = profile["organizations"] as? JsonArray ?: return emptyMap()
        if (organizations.isEmpty()) return emptyMap()
        val privateEnvelope = text(profile, "privateKey") ?: return emptyMap()
        if (!privateEnvelope.startsWith("2.")) return emptyMap()
        val privateBytes = runCatching { JvmBitwardenCrypto.decrypt(privateEnvelope, userKey) }.getOrNull() ?: return emptyMap()
        val keys = linkedMapOf<String, SymmetricKey>()
        val seen = mutableSetOf<String>()
        var rsaPrivate: java.security.PrivateKey? = null
        try {
            val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privateBytes))
            rsaPrivate = privateKey
            organizations.forEach { element ->
                val org = element as? JsonObject ?: return@forEach
                val id = text(org, "id") ?: return@forEach
                require(id.isNotBlank() && seen.add(id)) { "Duplicate organization identity" }
                val envelope = text(org, "key") ?: return@forEach
                val key = runCatching {
                    val type = envelope.substringBefore('.').toInt()
                    val digest = when (type) { 3 -> "SHA-256"; 4 -> "SHA-1"; else -> error("Unsupported organization key") }
                    val ciphertext = Base64.getDecoder().decode(envelope.substringAfter('.'))
                    val bytes = try {
                        Cipher.getInstance("RSA/ECB/OAEPPadding").run {
                            init(Cipher.DECRYPT_MODE, privateKey, OAEPParameterSpec(digest, "MGF1", MGF1ParameterSpec(digest), PSource.PSpecified.DEFAULT))
                            doFinal(ciphertext)
                        }
                    } finally { ciphertext.fill(0) }
                    try {
                        require(bytes.size == 64)
                        SymmetricKey(bytes.copyOfRange(0, 32), bytes.copyOfRange(32, 64))
                    } finally { bytes.fill(0) }
                }.getOrNull()
                if (key != null) keys[id] = key
            }
            return keys
        } catch (failure: Throwable) {
            keys.values.forEach(SymmetricKey::clear)
            throw failure
        } finally { privateBytes.fill(0); runCatching { rsaPrivate?.destroy() } }
    }

    fun cipherKey(source: JsonObject, userKey: SymmetricKey, organizations: Map<String, SymmetricKey>): SymmetricKey {
        val parent = text(source, "organizationId")?.takeIf(String::isNotBlank)?.let { organizations[it] ?: error("Organization key unavailable") } ?: userKey
        if (present(source, "encryptedByKeyId")) {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(byteArrayOf(0xa2.toByte(), 1, 4, 0x20, 0x58, 0x40))
            digest.update(parent.encKey); digest.update(parent.macKey)
            val bytes = digest.digest()
            try { require(text(source, "encryptedByKeyId") == bytes.take(16).joinToString("") { "%02x".format(it.toInt() and 255) }) }
            finally { bytes.fill(0) }
        }
        val wrapped = text(source, "key")?.takeIf(String::isNotBlank) ?: return parent.copy()
        require(wrapped.startsWith("2.")) { "Item key must be authenticated" }
        return JvmBitwardenCrypto.decryptSymmetricKey(wrapped, parent)
    }

    fun project(source: JsonObject, userKey: SymmetricKey, organizations: Map<String, SymmetricKey>, verifiedReprompt: Boolean = false): BitwardenVaultCipher {
        val id = text(source, "id")?.takeIf(String::isNotBlank) ?: error("Missing cipher identity")
        val type = int(source, "type") ?: error("Missing cipher type")
        val revision = text(source, "revisionDate").orEmpty()
        val deleted = text(source, "deletedDate")
        val org = text(source, "organizationId")
        fun unreadable(reason: BitwardenVaultReadOnlyReason) = BitwardenVaultCipher(id, type, "", "", text(source, "folderId"), bool(source, "favorite") ?: false, int(source, "reprompt") ?: 0, emptyMap(), emptyList(), emptyList(), emptyList(), revision, deleted, org, reason)
        if (type !in 1..5) return unreadable(BitwardenVaultReadOnlyReason.UNSUPPORTED_TYPE)
        if (bool(source, "viewPassword") == false) return unreadable(BitwardenVaultReadOnlyReason.SERVER_READ_ONLY)
        val reprompt = int(source, "reprompt") ?: 0
        if (reprompt !in 0..1) return unreadable(BitwardenVaultReadOnlyReason.SERVER_READ_ONLY)
        if (reprompt == 1 && !verifiedReprompt) return unreadable(BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED)
        if (present(source, "partialData") || source[section(type)] !is JsonObject || present(source, "data") && legacyData(source, type) == null) return unreadable(BitwardenVaultReadOnlyReason.PARTIAL_FORMAT)
        val key = runCatching { cipherKey(source, userKey, organizations) }.getOrNull() ?: return unreadable(BitwardenVaultReadOnlyReason.KEY_UNAVAILABLE)
        try {
            fun decrypt(value: String?): String = JvmBitwardenCrypto.decryptToString(value, key).orEmpty()
            val body = source[section(type)] as JsonObject
            listOf("fields", "attachments").forEach { require(!present(source, it) || source[it] is JsonArray) }
            require(!present(body, "uris") || body["uris"] is JsonArray)
            val values = valueNames(type).associateWith { decrypt(text(body, it)) }
            val fields = (source["fields"] as? JsonArray).orEmpty().map {
                val field = it as? JsonObject ?: error("Incomplete field")
                BitwardenVaultCustomField(decrypt(text(field, "name")), decrypt(text(field, "value")), int(field, "type") ?: error("Missing field type"), int(field, "linkedId"))
            }
            val uris = (body["uris"] as? JsonArray).orEmpty().map {
                val uri = it as? JsonObject ?: error("Incomplete URI")
                BitwardenVaultUri(decrypt(text(uri, "uri")), int(uri, "match"))
            }
            val attachments = (source["attachments"] as? JsonArray).orEmpty().map {
                val attachment = it as? JsonObject ?: error("Incomplete attachment")
                BitwardenVaultAttachment(text(attachment, "id") ?: error("Missing attachment identity"), decrypt(text(attachment, "fileName")), attachment["size"]?.jsonPrimitive?.content?.toLongOrNull()?.takeIf { it >= 0 } ?: error("Invalid attachment length"))
            }
            val name = text(source, "name")?.takeIf(String::isNotBlank) ?: error("Missing encrypted name")
            return BitwardenVaultCipher(id, type, decrypt(name), decrypt(text(source, "notes")), text(source, "folderId"), bool(source, "favorite") ?: false, int(source, "reprompt") ?: 0, values, fields, uris, attachments, revision, deleted, org,
                when { verifiedReprompt -> BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED; deleted != null -> BitwardenVaultReadOnlyReason.TRASHED; bool(source, "edit") == false || bool(source, "viewPassword") == false -> BitwardenVaultReadOnlyReason.SERVER_READ_ONLY; else -> null },
                protectedEditable = verifiedReprompt && deleted == null && bool(source, "edit") != false,
                nativePasskeyCount = if (type == 1) validateFido(body, key) else 0,
                opaqueTransferMetadata = type == 1 && (source.keys.any { it !in schemas.getValue("cipher").values } ||
                    body.keys.any { it !in schemas.getValue("login").values } || present(source, "archivedDate") ||
                    listOf("card", "identity", "secureNote", "sshKey").any { present(source, it) } ||
                    (source["collectionIds"] as? JsonArray).orEmpty().isNotEmpty() ||
                    listOf("fields", "uris", "attachments").any { section ->
                        val parent = if (section == "uris") body else source
                        (parent[section] as? JsonArray).orEmpty().any { row -> row.jsonObject.keys.any { it !in schemas.getValue(section).values } }
                    }),
                passwordHistory = if (!present(source, "passwordHistory")) emptyList() else runCatching {
                    source.getValue("passwordHistory").jsonArray.map { value ->
                        val row = value.jsonObject
                        require(row.keys == setOf("password", "lastUsedDate"))
                        val date = checkNotNull(text(row, "lastUsedDate"))
                        Instant.parse(date).toEpochMilli()
                        BitwardenLoginVersion(decrypt(text(row, "password")).also { require(it.isNotEmpty()) }, date)
                    }
                }.getOrNull())
        } catch (failure: Exception) { return unreadable(BitwardenVaultReadOnlyReason.UNREADABLE) }
        finally { key.clear() }
    }

    private fun validateFido(body: JsonObject, key: SymmetricKey): Int {
        if (!present(body, "fido2Credentials")) return 0
        val keys = body.getValue("fido2Credentials").jsonArray
        require(keys.size <= 128)
        for (item in keys) {
            val fields = item.jsonObject
            require(fields.keys.all { it in schemas.getValue("fido2Credentials").values })
            fun read(field: String) = JvmBitwardenCrypto.decryptToString(text(fields, field), key).orEmpty()
                .also { require(it.isNotBlank()) }
            val alg = bitwardenAlgorithm(read("keyType"), read("keyAlgorithm"), read("keyCurve"))
            val record = VaultPasskey("native", read("credentialId"), read("rpId"), "", "", "", "",
                publicKeyAlgorithm = alg, publicKey = "", privateKeyReference = "", signCount = read("counter").toLong())
            bitwardenKey(record, read("keyValue"))
        }
        return keys.size
    }

    fun patch(source: JsonObject?, draft: BitwardenVaultCipherDraft, key: SymmetricKey, now: String): JsonObject {
        require(draft.type in 1..5 && draft.name.isNotBlank() && draft.name.length <= 4096 && draft.notes.length <= 1_000_000)
        require(draft.reprompt in 0..1 && draft.values.keys.all { it in valueNames(draft.type) })
        require(source == null || int(source, "type") == draft.type) { "Type migration is unsupported" }
        val output = (source.orEmpty() - responseOnly).toMutableMap()
        fun encrypted(value: String) = JsonPrimitive(JvmBitwardenCrypto.encryptString(value, key))
        draft.passwordHistory?.let { history ->
            require(source == null && draft.id == null && draft.type == 1)
            output["passwordHistory"] = buildJsonArray {
                history.forEach { row ->
                    require(row.password.isNotEmpty())
                    Instant.parse(row.lastUsedDate)
                    add(buildJsonObject { put("password", encrypted(row.password)); put("lastUsedDate", row.lastUsedDate) })
                }
            }
        }
        output["type"] = JsonPrimitive(draft.type)
        output["name"] = encrypted(draft.name)
        output["notes"] = if (draft.notes.isEmpty()) JsonNull else encrypted(draft.notes)
        output["folderId"] = draft.folderId?.let(::JsonPrimitive) ?: JsonNull
        output["favorite"] = JsonPrimitive(draft.favorite)
        output["reprompt"] = JsonPrimitive(draft.reprompt)
        val sectionName = section(draft.type)
        val originalSection = source?.get(sectionName) as? JsonObject
        if (draft.type == 1 && originalSection != null) validateFido(originalSection, key)
        val body = originalSection.orEmpty().toMutableMap()
        draft.values.forEach { (name, value) ->
            if (draft.type == 1 && name == "password") {
                val oldEncrypted = text(originalSection ?: JsonObject(emptyMap()), "password")
                val old = JvmBitwardenCrypto.decryptToString(oldEncrypted, key).orEmpty()
                if (old != value && old.isNotEmpty()) {
                    val historyValue = source?.get("passwordHistory")?.takeUnless { it == JsonNull }
                    require(historyValue == null || historyValue is JsonArray) { "Unknown password history must be retained" }
                    val history = historyValue as? JsonArray ?: JsonArray(emptyList())
                    history.forEach { val entry = it as? JsonObject ?: error("Invalid history"); JvmBitwardenCrypto.decryptToString(text(entry, "password"), key); Instant.parse(text(entry, "lastUsedDate")) }
                    output["passwordHistory"] = JsonArray(listOf(buildJsonObject { put("password", oldEncrypted); put("lastUsedDate", now) }) + history)
                    body["passwordRevisionDate"] = JsonPrimitive(now)
                }
            }
            body[name] = if (value.isEmpty()) JsonNull else encrypted(value)
        }
        if (draft.type == 2 && "type" !in body) body["type"] = JsonPrimitive(0)
        draft.uris?.let { uris ->
            require(draft.type == 1 && uris.size <= 1000)
            val replacements = JsonArray(uris.map { uri -> buildJsonObject { put("uri", encrypted(uri.uri)); put("match", uri.match?.let(::JsonPrimitive) ?: JsonNull) } })
            body["uris"] = mergeArray(originalSection?.get("uris"), replacements, "uris", "uri", key)
            if (present(originalSection ?: JsonObject(emptyMap()), "uri")) body["uri"] = uris.firstOrNull()?.let { encrypted(it.uri) } ?: JsonNull
        }
        output[sectionName] = JsonObject(body)
        draft.customFields?.let { fields ->
            require(fields.size <= 1000)
            val replacements = JsonArray(fields.map { field ->
                require(field.type in 0..3)
                buildJsonObject { put("name", encrypted(field.name)); put("value", encrypted(field.value)); put("type", field.type); put("linkedId", field.linkedId?.let(::JsonPrimitive) ?: JsonNull) }
            })
            output["fields"] = mergeArray(source?.get("fields"), replacements, "fields", "name", key)
        }
        source?.takeIf { present(it, "data") }?.let {
            val oldData = legacyData(it, draft.type) ?: error("Legacy data is not mirrored")
            val data = oldData.toMutableMap()
            legacyFields(JsonObject(output), draft.type).forEach { (name, value) ->
                data[name] = when (name) {
                    "fields" -> mergeArray(oldData[name], value, "fields", "name", key)
                    "uris" -> mergeArray(oldData[name], value, "uris", "uri", key)
                    else -> value
                }
            }
            output["data"] = if (it["data"] is JsonObject) JsonObject(data) else JsonPrimitive(legacyServerKeys(JsonObject(data), legacyNames(draft.type)).toString())
        }
        source?.let { output["lastKnownRevisionDate"] = JsonPrimitive(text(it, "revisionDate") ?: error("Missing revision")) }
        return JsonObject(output)
    }
    /** Ciphertexts and opaque data must agree; server presentation and nullable normalization may differ. */
    fun confirms(expected: JsonObject, actual: JsonObject): Boolean = expected.all { (key, value) ->
        key == "lastKnownRevisionDate" || equivalent(value, actual[key], key)
    }
    private fun equivalent(expected: JsonElement?, actual: JsonElement?, section: String): Boolean {
        if ((expected == null || expected == JsonNull) && (actual == null || actual == JsonNull)) return true
        if (expected is JsonArray && actual is JsonArray) return expected.size == actual.size && expected.indices.all { equivalent(expected[it], actual[it], section) }
        if (expected is JsonObject && actual is JsonObject) return expected.all { (key, value) ->
            section == "attachments" && key in setOf("url", "sizeName") || equivalent(value, actual[key], key)
        }
        return expected == actual
    }
    private fun legacyNames(type: Int) = names("name notes fields passwordHistory") + schemas.getValue(section(type))
    private fun legacyFields(source: JsonObject, type: Int): JsonObject = JsonObject((source.filterKeys { it in setOf("name", "notes", "fields", "passwordHistory") } + (source[section(type)] as? JsonObject).orEmpty()).filterKeys { it in legacyNames(type).values })
    private fun legacyData(source: JsonObject, type: Int): JsonObject? = runCatching {
        val raw = source["data"]
        val objectValue = when (raw) { is JsonObject -> raw; is JsonPrimitive -> { require(raw.isString); BitwardenWireJson.parseObject(raw.content) }; else -> error("Invalid legacy document") }
        val schema = legacyNames(type)
        val output = linkedMapOf<String, JsonElement>()
        objectValue.forEach { (name, value) ->
            val key = schema[name.lowercase()] ?: name
            require(key !in output)
            output[key] = if (key in schemas && value is JsonArray) JsonArray(value.map { normalize(it.jsonObject, key) }) else value
        }
        val legacy = JsonObject(output)
        val mirrored = legacyFields(source, type)
        require(legacy["name"] is JsonPrimitive && legacy["name"] == mirrored["name"])
        legacy.filterKeys { it in schema.values }.forEach { (name, value) ->
            fun known(content: JsonElement?): JsonElement? = if (name in schemas && content is JsonArray) JsonArray(content.map { JsonObject(it.jsonObject.filterKeys { field -> field in schemas.getValue(name).values }) }) else content
            require(equivalent(known(value), known(mirrored[name]), name))
        }
        legacy
    }.getOrNull()
    private fun legacyServerKeys(value: JsonObject, schema: Map<String, String>): JsonObject = JsonObject(value.map { (name, content) ->
        val canonical = schema[name.lowercase()]
        val wireName = when (canonical) { null -> name; "ssn" -> "SSN"; else -> canonical.replaceFirstChar(Char::uppercaseChar) }
        wireName to if (canonical in schemas && content is JsonArray) JsonArray(content.map { legacyServerKeys(it.jsonObject, schemas.getValue(canonical!!)) }) else content
    }.toMap())
    /** Reserve exact duplicates before changed URI rules; never drop unknown array metadata. */
    private fun mergeArray(original: JsonElement?, replacement: JsonElement, section: String, identityName: String, key: SymmetricKey): JsonElement {
        val old = (original as? JsonArray).orEmpty().map { normalize(it.jsonObject, section) }
        val fresh = (replacement as? JsonArray).orEmpty().map { normalize(it.jsonObject, section) }
        val schema = schemas.getValue(section).values
        fun opaque(value: JsonObject) = value.keys.any { it !in schema }
        fun identity(value: JsonObject): List<Any?> = listOf(JvmBitwardenCrypto.decryptToString(text(value, identityName), key).orEmpty(), if (section == "uris") int(value, "match") else int(value, "type") ?: 0, int(value, "linkedId"))
        val used = mutableSetOf<Int>()
        val exact = fresh.map { item -> old.indices.firstOrNull { it !in used && identity(old[it]) == identity(item) }?.also { used += it } }
        val merged = fresh.mapIndexed { index, item ->
            val match = exact[index] ?: if (section == "uris") {
                val matches = old.indices.filter { it !in used && identity(old[it]).first() == identity(item).first() }
                require(matches.size <= 1) { "Ambiguous URI metadata" }
                matches.singleOrNull()
            } else null
            if (match == null) item else { used += match; JsonObject(old[match] + item) }
        }
        require(old.indices.none { it !in used && opaque(old[it]) }) { "Cannot discard unknown array metadata" }
        return JsonArray(merged)
    }
    private fun names(source: String): Map<String, String> = source.split(' ').associateBy(String::lowercase)
}
