package com.monicapass.kmp.ui.components

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.text.AnnotatedString
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Only decodes the selection's in-memory ClipEntry; never reads or writes a system clipboard. */
internal expect fun selectionClipText(entry: ClipEntry): String?

@Suppress("DEPRECATION")
@Composable
internal fun SensitiveSelectionContainer(content: @Composable () -> Unit) {
    val sensitive = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val lifetime = remember(sensitive) { booleanArrayOf(true) }
    DisposableEffect(lifetime) { onDispose { lifetime[0] = false } }
    val clipboard = remember(sensitive, lifetime) {
        object : Clipboard {
            override suspend fun getClipEntry(): ClipEntry? = null
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                if (!lifetime[0] || clipEntry == null) return
                val text = selectionClipText(clipEntry) ?: return
                currentCoroutineContext().ensureActive()
                if (lifetime[0]) sensitive.copySensitive(text)
            }
            override val nativeClipboard: NativeClipboard
                get() = throw UnsupportedOperationException("Use the sensitive text clipboard")
        }
    }
    val legacy = remember(sensitive, lifetime, scope) {
        object : ClipboardManager {
            override fun getText(): AnnotatedString? = null
            override fun setText(annotatedString: AnnotatedString) {
                scope.launch {
                    currentCoroutineContext().ensureActive()
                    if (lifetime[0]) sensitive.copySensitive(annotatedString.text)
                }
            }
            override fun setClip(clipEntry: ClipEntry?) { scope.launch { clipboard.setClipEntry(clipEntry) } }
        }
    }
    CompositionLocalProvider(LocalClipboard provides clipboard, LocalClipboardManager provides legacy) {
        SelectionContainer(content = content)
    }
}
