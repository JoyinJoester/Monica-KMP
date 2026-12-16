package com.monicapass.kmp.domain

import com.google.re2j.Pattern

internal actual fun validUrlRegex(pattern: String): Boolean = pattern.length <= 2048 &&
    runCatching { Pattern.compile(pattern) }.isSuccess
