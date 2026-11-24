package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import com.monicapass.kmp.ui.components.SensitiveDetailField

@Composable
internal fun WalletMigrationCopyField(label: String, value: String, hidden: Boolean = false, copyValue: String = value) =
    SensitiveDetailField(label, value, hidden, copyValue)
