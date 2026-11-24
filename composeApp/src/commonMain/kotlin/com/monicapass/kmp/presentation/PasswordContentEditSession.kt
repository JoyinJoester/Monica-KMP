package com.monicapass.kmp.presentation

import com.monicapass.kmp.ui.password.PasswordDetailScope

/** One editor opening, including its navigation row and complete loaded project. */
internal class PasswordContentEditSession(
    val detailScope: PasswordDetailScope,
    internal val viewGeneration: Long,
    internal val uiGeneration: Long,
    internal val vaultGeneration: Long,
)
