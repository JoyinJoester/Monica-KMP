// Kotpass 0.13 exposes only a String-based XML encoder. Keep its version-specific
// header, KDF and block writers together here so upgrades fail at compile time.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptionSaltGenerator
import app.keemobile.kotpass.cryptography.KeyTransform
import app.keemobile.kotpass.cryptography.format.BaseCiphers
import app.keemobile.kotpass.cryptography.format.BaseKdfProvider
import app.keemobile.kotpass.cryptography.format.TwofishCipher
import app.keemobile.kotpass.database.ContentBlocks
import app.keemobile.kotpass.database.KeePassDatabase
import app.keemobile.kotpass.database.header.DatabaseHeader
import app.keemobile.kotpass.database.modifiers.binaries
import app.keemobile.kotpass.database.modifiers.regenerateVectors
import app.keemobile.kotpass.models.XmlContext
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.ForwardingSink
import okio.Sink
import okio.buffer
import okio.gzip

private val nativeCiphers = BaseCiphers.entries + TwofishCipher

private class LimitedSink(destination: Sink, limit: Int) : ForwardingSink(destination) {
    private var remaining = limit.toLong()
    override fun write(source: Buffer, byteCount: Long) {
        if (byteCount > remaining) failure(KeePassFailureCode.RESOURCE_LIMIT)
        remaining -= byteCount
        super.write(source, byteCount)
    }
}

private fun KeePassDatabase.payload(headerHash: ByteString, limit: Int): ByteArray {
    val buffer = Buffer()
    val destination: Sink = if (header.compression == DatabaseHeader.Compression.GZip) LimitedSink(buffer, limit).gzip() else buffer
    LimitedSink(destination, limit).buffer().use { sink ->
        val generator = when (this) {
            is KeePassDatabase.Ver3x -> EncryptionSaltGenerator.create(header.innerRandomStreamId, header.innerRandomStreamKey)
            is KeePassDatabase.Ver4x -> {
                innerHeader.writeTo(sink)
                EncryptionSaltGenerator.create(innerHeader.randomStreamId, innerHeader.randomStreamKey)
            }
        }
        val xml = if (this is KeePassDatabase.Ver3x) content.copy(meta = content.meta.copy(headerHash = headerHash)) else content
        val context = XmlContext.Encode.Encrypted(header.version, binaries, generator)
        NativeKeePassXmlParser(mutableSetOf()).writeContent(context, xml, limit) { sink.writeUtf8(it) }
    }
    // Kotpass cipher providers consume one contiguous payload, including the v3 framing.
    val raw = buffer.readByteArray()
    if (this !is KeePassDatabase.Ver3x) return raw
    return try {
        buffer.write(header.streamStartBytes)
        ContentBlocks.writeContentBlocksVer3x(buffer, raw)
        buffer.readByteArray()
    } finally { raw.fill(0) }
}

internal fun KeePassDatabase.encodeNative(limit: Int = MAX_NATIVE_BYTES): ByteArray {
    val db = regenerateVectors(cipherProviders = nativeCiphers)
    val output = Buffer()
    db.header.writeTo(output)
    val headerHash = output.sha256()
    val seed = db.header.masterSeed.toByteArray()
    val transformed = KeyTransform.transformedKey(BaseKdfProvider, db.header, db.credentials)
    try {
        if (db is KeePassDatabase.Ver4x) {
            val key = KeyTransform.hmacKey(seed, transformed)
            val mac = try { output.hmacSha256(key.toByteString()) } finally { key.fill(0) }
            output.write(headerHash).write(mac)
        }
        val cipher = nativeCiphers.single { it.uuid == db.header.cipherId }
        val payload = db.payload(headerHash, limit)
        val key = KeyTransform.masterKey(seed, transformed)
        val ciphertext = try {
            cipher.encrypt(key, db.header.encryptionIV.toByteArray(), payload)
        } finally {
            key.fill(0)
            payload.fill(0)
        }
        LimitedSink(output, limit).buffer().use { sink ->
            when (db) {
                is KeePassDatabase.Ver3x -> sink.write(ciphertext)
                is KeePassDatabase.Ver4x -> ContentBlocks.writeContentBlocksVer4x(sink, ciphertext, seed, transformed)
            }
        }
        if (output.size > limit) failure(KeePassFailureCode.RESOURCE_LIMIT)
        return output.readByteArray()
    } finally { transformed.fill(0) }
}
