package com.monicapass.kmp.presentation

import com.monicapass.kmp.platform.PreparedPhoto

/** An in-memory selection bound to the editor and the authentication that opened the picker. */
internal class PhotoImportSelection internal constructor(
    val ownerId: String, val fileName: String, val photo: PreparedPhoto,
    internal val uiGeneration: Long, internal val vaultGeneration: Long,
) {
    internal var confirming = false
    internal var used = false
}
