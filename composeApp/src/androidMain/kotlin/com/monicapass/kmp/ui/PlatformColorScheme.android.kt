package com.monicapass.kmp.ui

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import android.app.Activity
import android.content.ContextWrapper

@Composable
internal actual fun platformDynamicColorScheme(dark: Boolean): ColorScheme? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        remember(context, LocalConfiguration.current, dark) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
    } else null

@Composable
internal actual fun platformSystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        // Dialog compositions have their own window; never apply their contrast to the host.
        var parent = view.parent
        var dialogWindow = (view as? DialogWindowProvider)?.window
        while (dialogWindow == null && parent != null) {
            dialogWindow = (parent as? DialogWindowProvider)?.window
            parent = parent.parent
        }
        val window = dialogWindow ?: run {
            var context = view.context
            while (context is ContextWrapper && context !is Activity) context = context.baseContext
            (context as? Activity)?.window
        } ?: return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
