package com.monicapass.kmp.domain

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Steam Guard uses a 160-bit shared secret. Reject malformed or truncated maFiles. */
@OptIn(ExperimentalEncodingApi::class)
fun decodeSteamSharedSecret(value: String): ByteArray {
    val clean = value.filterNot(Char::isWhitespace).replace('-', '+').replace('_', '/')
    require(clean.isNotEmpty() && clean.length % 4 != 1)
    val unpadded = clean.trimEnd('=')
    require('=' !in unpadded)
    val padded = unpadded + "=".repeat((4 - unpadded.length % 4) % 4)
    require(clean == unpadded || clean == padded)
    val decoded = Base64.Default.decode(padded)
    require(decoded.size == 20 && Base64.Default.encode(decoded) == padded)
    return decoded
}
