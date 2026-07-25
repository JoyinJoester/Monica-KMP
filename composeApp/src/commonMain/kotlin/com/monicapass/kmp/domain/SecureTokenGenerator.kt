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
    require(wordCount in 2..24) { "Passphrase word count must be between 2 and 24" }
    require(separator.length <= 8) { "Passphrase separator is too long" }
    val customPool = customWords.map(String::trim).filter(String::isNotBlank).distinct()
    val pool = customPool.ifEmpty { PASSPHRASE_WORDS.asList() }
    val words = MutableList(wordCount) {
        val word = pool[secureWordIndex(pool.size, randomBytes)]
        if (capitalize) word.replaceFirstChar(Char::uppercaseChar) else word
    }
    customWord?.trim()?.takeIf(String::isNotBlank)?.let { word ->
        val normalized = if (capitalize) word.replaceFirstChar(Char::uppercaseChar) else word
        words[secureWordIndex(words.size, randomBytes)] = normalized
    }
    if (includeNumber) {
        words[words.lastIndex] += secureWordIndex(100, randomBytes).toString().padStart(2, '0')
    }
    return words.joinToString(separator)
}

private fun secureWordIndex(bound: Int, randomBytes: (Int) -> ByteArray): Int {
    require(bound > 0)
    val bytes = randomBytes(4)
    require(bytes.size >= 4) { "Random source returned too few bytes" }
    val value = ((bytes[0].toLong() and 0xff) shl 24) or
        ((bytes[1].toLong() and 0xff) shl 16) or
        ((bytes[2].toLong() and 0xff) shl 8) or
        (bytes[3].toLong() and 0xff)
    bytes.fill(0)
    return (value % bound).toInt()
}

private val PASSPHRASE_WORDS = arrayOf(
    "amber", "anchor", "apple", "arctic", "atlas", "autumn", "badge", "bamboo",
    "beacon", "berry", "birch", "blossom", "blue", "breeze", "bridge", "bronze",
    "cactus", "candle", "canyon", "cedar", "cherry", "circle", "cloud", "cobalt",
    "comet", "coral", "cosmos", "crystal", "dawn", "delta", "desert", "ember",
    "fable", "falcon", "fern", "flame", "forest", "frost", "garden", "glacier",
    "gold", "harbor", "hazel", "honey", "island", "jade", "jasmine", "juniper",
    "kiwi", "lantern", "lavender", "lemon", "linen", "maple", "marble", "meadow",
    "mercury", "mint", "mist", "moon", "morning", "nebula", "ocean", "olive",
    "opal", "orbit", "orchid", "paper", "pearl", "pepper", "pine", "planet",
    "plum", "prairie", "quartz", "rain", "raven", "reed", "river", "rocket",
    "rose", "ruby", "sable", "saffron", "sage", "satin", "scarlet", "shadow",
    "silver", "sky", "snow", "solar", "spice", "spruce", "star", "stone",
    "storm", "summer", "sunset", "teal", "thunder", "tiger", "topaz", "trail",
    "violet", "walnut", "willow", "winter", "yarrow", "zenith",
)
