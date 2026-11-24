package com.monicapass.kmp.domain

data class WordPasswordPolicy(
    val length: Int = 20,
    val firstLetterUppercase: Boolean = true,
    val includeNumbers: Boolean = true,
    val separator: String = "-",
    val separatorCountsTowardsLength: Boolean = false,
    val segmentLength: Int = 0,
) {
    init {
        require(length in 4..128)
        require(segmentLength in 0..32)
    }
}

fun buildWordPassword(
    words: List<String>,
    numberSuffix: String,
    policy: WordPasswordPolicy,
): String {
    require(words.any(String::isNotBlank)) { "At least one generated word is required" }
    var content = words.joinToString("") { it.trim() }.filter(Char::isLetterOrDigit)
    if (policy.firstLetterUppercase && content.isNotEmpty()) {
        content = content.replaceFirstChar(Char::uppercaseChar)
    }
    if (policy.includeNumbers) {
        val digits = numberSuffix.filter(Char::isDigit).ifEmpty { "00" }.take(2)
        content = content.take((policy.length - digits.length).coerceAtLeast(0)) + digits
    }
    if (content.length < policy.length) {
        content = (content + words.joinToString("") { it.reversed() }).take(policy.length)
    } else {
        content = content.take(policy.length)
    }

    val segmentLength = policy.segmentLength.takeIf { it > 0 && it < policy.length }
    val separator = policy.separator.firstOrNull()?.toString().orEmpty()
    if (segmentLength == null || separator.isEmpty()) return content
    if (!policy.separatorCountsTowardsLength) return content.chunked(segmentLength).joinToString(separator)

    val maxSeparators = (policy.length - 1) / segmentLength
    val contentLength = (policy.length - maxSeparators).coerceAtLeast(1)
    return content.take(contentLength).chunked(segmentLength).joinToString(separator).take(policy.length)
}
