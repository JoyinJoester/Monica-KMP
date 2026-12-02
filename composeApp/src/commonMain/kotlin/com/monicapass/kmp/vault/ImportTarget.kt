package com.monicapass.kmp.vault

data class ImportTarget internal constructor(val generation: Long, val revision: Long, val activePasswords: Int)
