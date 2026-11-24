package com.monicapass.kmp.steam

import java.io.ByteArrayOutputStream
import java.math.BigInteger

internal class SteamProtoWriter {
    private val output = ByteArrayOutputStream()

    fun toByteArray(): ByteArray = output.toByteArray()

    fun writeVarint(field: Int, value: Long) {
        writeTag(field, 0)
        writeVarintRaw(value)
    }

    fun writeUint64(field: Int, value: Long) = writeVarint(field, value)

    fun writeBool(field: Int, value: Boolean) = writeVarint(field, if (value) 1L else 0L)

    fun writeString(field: Int, value: String) = writeBytes(field, value.encodeToByteArray())

    fun writeBytes(field: Int, bytes: ByteArray) {
        writeTag(field, 2)
        writeVarintRaw(bytes.size.toLong())
        output.write(bytes)
    }

    fun writeMessage(field: Int, message: SteamProtoWriter) = writeBytes(field, message.toByteArray())

    fun writeFixed64(field: Int, value: Long) {
        writeTag(field, 1)
        var current = value
        repeat(8) {
            output.write((current and 0xffL).toInt())
            current = current shr 8
        }
    }

    private fun writeTag(field: Int, wireType: Int) = writeVarintRaw(((field shl 3) or wireType).toLong())

    private fun writeVarintRaw(value: Long) {
        var current = if (value < 0) {
            BigInteger.valueOf(value).and(UNSIGNED_LONG_MASK)
        } else {
            BigInteger.valueOf(value)
        }
        val mask = BigInteger.valueOf(0x7f)
        val continuation = BigInteger.valueOf(0x80)
        while (current > mask) {
            output.write(current.and(mask).or(continuation).toInt())
            current = current.shiftRight(7)
        }
        output.write(current.toInt())
    }

    private companion object {
        val UNSIGNED_LONG_MASK: BigInteger = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)
    }
}

internal data class SteamProtoField(
    val number: Int,
    val wireType: Int,
    val varint: Long? = null,
    val bytes: ByteArray? = null,
) {
    val asString: String
        get() = bytes?.decodeToString().orEmpty()

    val asInt: Int
        get() = varint?.toInt() ?: 0

    val asLong: Long
        get() = varint ?: 0L
}

internal class SteamProtoReader(private val data: ByteArray) {
    private var position = 0

    fun parseAll(): List<SteamProtoField> {
        val fields = mutableListOf<SteamProtoField>()
        while (position < data.size) {
            val key = readVarintRaw()
            val field = (key shr 3).toInt()
            val wire = (key and 0x7L).toInt()
            require(field in 1..536870911 && key ushr 32 == 0L) { "Invalid Steam protobuf tag" }
            fields += when (wire) {
                0 -> SteamProtoField(field, wire, varint = readVarintRaw())
                1 -> SteamProtoField(field, wire, bytes = readBytes(8))
                2 -> SteamProtoField(field, wire, bytes = readBytes(readVarintRaw().toInt()))
                5 -> SteamProtoField(field, wire, bytes = readBytes(4))
                else -> error("Unsupported Steam protobuf wire type $wire")
            }
        }
        return fields
    }

    fun parse(): Map<Int, SteamProtoField> = parseAll().associateBy(SteamProtoField::number)

    private fun readVarintRaw(): Long {
        var result = 0L
        for (index in 0..9) {
            require(position < data.size) { "Truncated Steam protobuf varint" }
            val value = data[position++].toInt() and 255
            require(index != 9 || value <= 1) { "Steam protobuf varint overflow" }
            result = result or ((value and 127).toLong() shl (index * 7))
            if (value and 128 == 0) return result
        }
        error("Steam protobuf varint overflow")
    }

    private fun readBytes(length: Int): ByteArray {
        require(length >= 0 && length <= data.size - position) { "Steam protobuf field exceeds response bounds" }
        return data.copyOfRange(position, position + length).also { position += length }
    }

    companion object {
        fun decodePackedVarints(bytes: ByteArray): List<Long> {
            val reader = SteamProtoReader(bytes)
            return buildList { while (reader.position < bytes.size) add(reader.readVarintRaw()) }
        }
        private val SIGNED_LONG_MAX: BigInteger = BigInteger.valueOf(Long.MAX_VALUE)
    }
}
