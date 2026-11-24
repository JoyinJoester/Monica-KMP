package com.monicapass.kmp.ui.components

import androidx.compose.ui.platform.ClipEntry

internal actual fun selectionClipText(entry: ClipEntry): String? =
    entry.clipData.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text?.toString()
