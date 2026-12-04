package com.monicapass.kmp.presentation

import com.ibm.icu.text.Transliterator

private val vaultTitleTransliterator by lazy { Transliterator.getInstance("Any-Latin; Latin-ASCII") }

internal actual fun transliterateVaultTitle(title: String): String {
    val transliterator = vaultTitleTransliterator
    return synchronized(transliterator) { transliterator.transliterate(title) }
}
