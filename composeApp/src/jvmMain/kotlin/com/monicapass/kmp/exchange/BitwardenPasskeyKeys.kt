package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.passkey.PasskeyWebAuthn
import com.monicapass.kmp.passkey.PortablePasskeyCrypto
import com.monicapass.kmp.passkey.PasskeyStorage
import java.util.Base64

internal actual fun bitwardenKey(record: VaultPasskey, value: String): VaultPasskey {
    fun canonical(text: String): String {
        require(text.length in 1..16384)
        val raw = Base64.getUrlDecoder().decode(text.replace('+', '-').replace('/', '_'))
        return try { PasskeyWebAuthn.base64Url(raw) } finally { raw.fill(0) }
    }
    val alg = PortablePasskeyCrypto.select(listOf(record.publicKeyAlgorithm), PasskeyStorage.BITWARDEN)
    require(record.fido2Extensions == null && record.androidBackupMetadata?.get("fido2Extensions") == null &&
        record.mdbxMetadata?.get("fido2_extensions") == null)
    val pkcs8 = canonical(value)
    require(record.privateKeyPkcs8 == null || pkcs8 == record.privateKeyPkcs8)
    val spki = PortablePasskeyCrypto.derivePublic(alg, pkcs8)
    return record.copy(privateKeyPkcs8 = pkcs8, privateKeyReference = "", passkeyMode = VaultPasskey.softwareMode(alg),
        publicKey = record.publicKey.takeIf { it.isNotBlank() }?.let(::canonical) ?: spki
    ).also { PortablePasskeyCrypto.validate(it) }
}
