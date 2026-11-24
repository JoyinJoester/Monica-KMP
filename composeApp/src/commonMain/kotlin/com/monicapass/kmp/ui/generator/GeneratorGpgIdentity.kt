package com.monicapass.kmp.ui.generator

/** Original GpgKeyGenerator identity rules, available before a platform key operation starts. */
internal fun isValidGeneratorGpgName(value: String): Boolean = value.isNotBlank() && value.length <= 128 &&
    value.none { it.isISOControl() || it in "<>" }

internal fun isValidGeneratorGpgEmail(value: String): Boolean = value.isEmpty() ||
    (value.length <= 254 && value.none { it.isWhitespace() || it in "<>" || it.isISOControl() } &&
        Regex("[^@]+@[^@]+\\.[^@]+").matches(value))
