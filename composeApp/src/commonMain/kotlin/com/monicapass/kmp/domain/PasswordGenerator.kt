package com.monicapass.kmp.domain

data class PasswordGeneratorPolicy(
    val length: Int = 20,
    val includeUppercase: Boolean = true,
    val includeLowercase: Boolean = true,
    val includeDigits: Boolean = true,
    val includeSymbols: Boolean = true,
    val excludeSimilar: Boolean = true,
    val excludeAmbiguous: Boolean = true,
    val customSymbols: String = "",
    val uppercaseMin: Int = 1,
    val lowercaseMin: Int = 1,
    val digitsMin: Int = 1,
    val symbolsMin: Int = 1,
) {
    init {
        require(length in 8..128) { "Password length must be between 8 and 128" }
        require(includeUppercase || includeLowercase || includeDigits || includeSymbols) {
            "At least one character group must be enabled"
        }
        require(listOf(uppercaseMin, lowercaseMin, digitsMin, symbolsMin).all { it >= 0 }) {
            "Minimum character counts cannot be negative"
        }
        val required = (if (includeUppercase) uppercaseMin else 0) +
            (if (includeLowercase) lowercaseMin else 0) +
            (if (includeDigits) digitsMin else 0) +
            (if (includeSymbols) symbolsMin else 0)
        require(required <= length) { "Minimum character counts exceed password length" }
    }
}

fun generateSecurePassword(
    policy: PasswordGeneratorPolicy,
    randomBytes: (Int) -> ByteArray,
): String {
    val groups = buildList {
        if (policy.includeUppercase) add(UPPERCASE to policy.uppercaseMin)
        if (policy.includeLowercase) add(LOWERCASE to policy.lowercaseMin)
        if (policy.includeDigits) add(DIGITS to policy.digitsMin)
        if (policy.includeSymbols) add(policy.customSymbols.ifBlank { SYMBOLS } to policy.symbolsMin)
    }.map { (group, minimum) ->
        val filtered = group
            .let { value -> if (policy.excludeSimilar) value.filterNot(SIMILAR::contains) else value }
            .let { value -> if (policy.excludeAmbiguous) value.filterNot(AMBIGUOUS::contains) else value }
        filtered to minimum
    }.filter { (group, _) -> group.isNotEmpty() }
    require(groups.isNotEmpty()) { "No characters remain after applying exclusions" }
    require(groups.sumOf { it.second } <= policy.length) { "Password is too short for the minimum character counts" }

    val all = groups.joinToString("") { it.first }
    val result = CharArray(policy.length)
    var resultIndex = 0
    groups.forEach { (group, minimum) ->
        repeat(minimum) {
            result[resultIndex++] = group[randomIndex(group.length, randomBytes)]
        }
    }
    for (index in resultIndex until result.size) {
        result[index] = all[randomIndex(all.length, randomBytes)]
    }
    for (index in result.lastIndex downTo 1) {
        val swapWith = randomIndex(index + 1, randomBytes)
        val value = result[index]
        result[index] = result[swapWith]
        result[swapWith] = value
    }
    return result.concatToString()
}

private fun randomIndex(bound: Int, randomBytes: (Int) -> ByteArray): Int {
    require(bound in 1..256)
    val limit = 256 - (256 % bound)
    while (true) {
        val bytes = randomBytes(1)
        require(bytes.isNotEmpty()) { "Random source returned no data" }
        val value = bytes[0].toInt() and 0xff
        bytes.fill(0)
        if (value < limit) return value % bound
    }
}

private const val UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
private const val LOWERCASE = "abcdefghijklmnopqrstuvwxyz"
private const val DIGITS = "0123456789"
private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}:,.?"
private const val SIMILAR = "0OlI1"
private const val AMBIGUOUS = "{}[]()/~`'"
