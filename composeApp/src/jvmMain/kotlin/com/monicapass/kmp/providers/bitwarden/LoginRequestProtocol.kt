package com.monicapass.kmp.providers.bitwarden

import java.math.BigInteger
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*

/** Matches the Android login request protocol, including the EFF long word list. */
internal object LoginRequestProtocol {
    private val words by lazy {
        checkNotNull(javaClass.getResourceAsStream("/bitwarden/words.txt")).bufferedReader().use { it.readLines() }.also {
            require(it.size == 7776 && it.toSet().size == it.size)
            require(it.all { word -> word.isNotBlank() && word.all { c -> c in 'a'..'z' || c == '-' } })
        }
    }
    private val ID = Regex("[a-zA-Z0-9_-]{1,128}")

    private fun JsonObject.field(name: String): JsonElement? {
        val matches = entries.filter { it.key.equals(name, true) }
        require(matches.size <= 1)
        return matches.singleOrNull()?.value?.takeUnless { it is JsonNull }
    }

    private fun JsonObject.string(name: String, limit: Int): String? = field(name)?.jsonPrimitive?.let {
        require(it.isString && it.content.length <= limit)
        it.content.takeIf(String::isNotBlank)
    }

    private class Candidate(val raw: JsonObject, val id: String, val device: String?, val created: Long)

    fun pending(root: JsonObject, account: BitwardenVaultAccount, owner: String, generation: Long,
        now: Long): List<BitwardenLoginRequest> {
        val deviceId = account.deviceIdentifier
        check(root.field("continuationToken") == null)
        val rows = requireNotNull(root.field("data")).jsonArray
        require(rows.size <= 4096)
        val candidates = rows.map { element ->
            val raw = element.jsonObject
            val id = requireNotNull(raw.string("id", 128))
            require(ID.matches(id))
            val created = Instant.parse(requireNotNull(raw.string("creationDate", 64))).toEpochMilli()
            require(created > 0 && created < Long.MAX_VALUE - 900_000)
            Candidate(raw, id, raw.string("requestDeviceIdentifier", 256), created)
        }
        require(candidates.distinctBy { it.id }.size == candidates.size)
        val at = now
        // Group before filtering: an answered or malformed newer attempt retires the old one.
        return candidates.groupBy { it.device?.let { d -> "device:$d" } ?: "id:${it.id}" }.values.mapNotNull { group ->
            val latest = group.maxOf { it.created }
            val row = group.singleOrNull { it.created == latest } ?: return@mapNotNull null
            val raw = row.raw
            if (row.device == deviceId || latest > at + 30_000 || at >= latest + 900_000 ||
                raw.field("responseDate") != null || raw.field("requestApproved")?.let { it != JsonPrimitive(false) } == true ||
                raw.string("key", 4096) != null || raw.string("masterPasswordHash", 4096) != null) return@mapNotNull null
            val encoded = raw.string("publicKey", 1024) ?: return@mapNotNull null
            val phrase = try {
                val bytes = Base64.getDecoder().decode(encoded)
                val rsa = rsaKey(bytes)
                require(rsa.encoded.contentEquals(bytes))
                derive(account.email.lowercase(), bytes, words)
            } catch (_: Exception) { return@mapNotNull null }
            BitwardenLoginRequest(row.id, row.device, raw.string("requestDeviceType", 96).orEmpty(),
                raw.string("requestIpAddress", 128).orEmpty(), latest, encoded, phrase,
                owner, generation)
        }.sortedByDescending { it.createdAt }
    }

    fun answer(shown: BitwardenLoginRequest, approve: Boolean, account: BitwardenVaultAccount): JsonObject {
        val envelope = if (approve) {
            val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, rsaKey(Base64.getDecoder().decode(shown.publicKey)))
            val encoded = Base64.getDecoder().decode(account.vaultKeyBase64)
            try { require(encoded.size == 64); "4." + Base64.getEncoder().encodeToString(cipher.doFinal(encoded)) }
            finally { encoded.fill(0) }
        } else ""
        return buildJsonObject {
            put("deviceIdentifier", account.deviceIdentifier)
            put("key", envelope)
            put("requestApproved", approve)
        }
    }

    private fun rsaKey(bytes: ByteArray): RSAPublicKey {
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes)) as RSAPublicKey
        require(key.modulus.bitLength() == 2048 && key.publicExponent == java.math.BigInteger.valueOf(65537))
        return key
    }

    private fun derive(userId: String, publicKeySpki: ByteArray, words: List<String>): String {
        // A single expand block is enough for the protocol's 32-byte output. HMAC hashes
        // a long SPKI key internally; adding HKDF Extract here would change the phrase.
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(publicKeySpki, "HmacSHA256"))
        mac.update(userId.toByteArray(Charsets.UTF_8))
        val hash = mac.doFinal(byteArrayOf(1))
        return try {
            var number = BigInteger(1, hash)
            val radix = BigInteger.valueOf(words.size.toLong())
            List(5) {
                val parts = number.divideAndRemainder(radix)
                number = parts[0]
                words[parts[1].toInt()]
            }.joinToString("-")
        } finally {
            hash.fill(0)
        }
    }
}
