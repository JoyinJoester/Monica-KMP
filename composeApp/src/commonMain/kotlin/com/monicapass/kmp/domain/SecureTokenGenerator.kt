package com.monicapass.kmp.domain

private const val TOKEN_ALPHABET = "0123456789"

fun generateSecureToken(
    length: Int,
    alphabet: String = TOKEN_ALPHABET,
    randomBytes: (Int) -> ByteArray,
): String {
    require(length in 1..256) { "Token length must be between 1 and 256" }
    require(alphabet.isNotEmpty()) { "Token alphabet must not be empty" }
    val result = CharArray(length)
    val limit = 256 - (256 % alphabet.length)
    var index = 0
    while (index < length) {
        val bytes = randomBytes(1)
        require(bytes.isNotEmpty()) { "Random source returned no data" }
        val value = bytes[0].toInt() and 0xff
        bytes.fill(0)
        if (value < limit) {
            result[index++] = alphabet[value % alphabet.length]
        }
    }
    return result.concatToString()
}

fun generateSecurePassphrase(
    wordCount: Int,
    separator: String = "-",
    capitalize: Boolean = false,
    includeNumber: Boolean = false,
    customWord: String? = null,
    customWords: List<String> = emptyList(),
    randomBytes: (Int) -> ByteArray,
): String {
    require(wordCount in 1..24) { "Passphrase word count must be between 1 and 24" }
    require(separator.length <= 8) { "Passphrase separator is too long" }
    val customPool = (customWords + listOfNotNull(customWord)).map(String::trim).filter(String::isNotBlank).distinct()
    val guaranteedCustomIndex = if (customPool.isEmpty()) -1 else secureWordIndex(wordCount, randomBytes)
    val words = MutableList(wordCount) { index ->
        val useCustom = index == guaranteedCustomIndex || (customPool.isNotEmpty() && secureWordIndex(100, randomBytes) < 35)
        val pool = if (useCustom) customPool else monicaPassphraseWords
        val word = pool[secureWordIndex(pool.size, randomBytes)]
        if (capitalize) word.replaceFirstChar(Char::uppercaseChar) else word
    }
    if (includeNumber) {
        val index = secureWordIndex(wordCount, randomBytes)
        val lower = when (wordCount) { 1 -> 1000; 2 -> 100; else -> 10 }
        words[index] += (lower + secureWordIndex(lower * 9, randomBytes)).toString()
    }
    return words.joinToString(separator)
}

internal fun secureWordIndex(bound: Int, randomBytes: (Int) -> ByteArray): Int {
    require(bound > 0)
    val limit = (1L shl 32) - ((1L shl 32) % bound)
    while (true) {
        val bytes = randomBytes(4)
        require(bytes.size >= 4) { "Random source returned too few bytes" }
        val value = ((bytes[0].toLong() and 0xff) shl 24) or
            ((bytes[1].toLong() and 0xff) shl 16) or
            ((bytes[2].toLong() and 0xff) shl 8) or (bytes[3].toLong() and 0xff)
        bytes.fill(0)
        if (value < limit) return (value % bound).toInt()
    }
}
