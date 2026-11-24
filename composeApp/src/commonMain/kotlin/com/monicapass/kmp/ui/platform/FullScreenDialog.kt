package com.monicapass.kmp.ui.platform

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.window.Dialog
import com.monicapass.kmp.ui.platformSystemBarAppearance

/** Configure the child window from inside its composition so Android resolves that window. */
@Composable
internal fun FullScreenDialog(
    onDismissRequest: () -> Unit,
    darkBackground: Boolean = MaterialTheme.colorScheme.surface.luminance() < .5f,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = fullScreenDialogProperties()) {
        platformSystemBarAppearance(darkBackground)
        content()
    }
}
