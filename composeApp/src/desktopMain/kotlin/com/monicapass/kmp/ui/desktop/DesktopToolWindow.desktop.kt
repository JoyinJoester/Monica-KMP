package com.monicapass.kmp.ui.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.platform.DesktopMonicaIcon
import com.monicapass.kmp.platform.applyDesktopWindowAppearance
import com.monicapass.kmp.platform.setPlatformScreenCaptureProtection
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import javax.swing.JDialog
import javax.swing.WindowConstants

internal val LocalDesktopToolOwner = staticCompositionLocalOf<java.awt.Window?> { null }

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
actual fun DesktopToolWindow(title: String, protected: Boolean, interfaceScalePercent: Int, onClose: () -> Unit,
    attachClose: (() -> Unit) -> (() -> Unit), content: @Composable (activateMain: () -> Unit) -> Unit) {
    val owner = LocalDesktopToolOwner.current ?: return // Offscreen tests never create an OS window.
    val currentContent by rememberUpdatedState(content)
    val currentTitle by rememberUpdatedState(title)
    val currentProtected by rememberUpdatedState(protected)
    val currentClose by rememberUpdatedState(onClose)
    val currentScale by rememberUpdatedState(interfaceScalePercent)
    val colors by rememberUpdatedState(MaterialTheme.colorScheme)
    val typography by rememberUpdatedState(MaterialTheme.typography)
    val shapes by rememberUpdatedState(MaterialTheme.shapes)
    DisposableEffect(owner) {
        val dialog = createDesktopToolDialog(owner)
        val panel = ComposePanel()
        var retired by mutableStateOf(false)
        fun retire() {
            if (retired) return
            // Revoke rendering before an asynchronous EDT disposal can run.
            retired = true
            val dispose = { dialog.isVisible = false; panel.dispose(); dialog.dispose() }
            if (EventQueue.isDispatchThread()) dispose() else EventQueue.invokeLater(dispose)
        }
        val detach = attachClose(::retire)
        panel.setContent {
            val baseDensity = LocalDensity.current
            val density = Density(baseDensity.density * currentScale / 100f, baseDensity.fontScale)
            if (!retired) CompositionLocalProvider(LocalDensity provides density) {
                MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
                    SideEffect {
                        dialog.title = currentTitle
                        panel.background = java.awt.Color(colors.surface.toArgb(), true)
                        applyDesktopWindowAppearance(dialog, colors.surface.toArgb(), colors.onSurface.toArgb(), colors.surface.luminance() < .5f)
                        setPlatformScreenCaptureProtection(dialog, currentProtected)
                    }
                    currentContent {
                        owner.toFront()
                        owner.requestFocus()
                    }
                }
            }
        }
        dialog.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(event: WindowEvent) { currentClose() }
        })
        dialog.contentPane.add(panel)
        val screen = owner.graphicsConfiguration.bounds
        dialog.setSize((1000 * currentScale / 100).coerceAtMost(screen.width),
            (720 * currentScale / 100).coerceAtMost(screen.height))
        dialog.setLocationRelativeTo(owner)
        // Owned native windows are recognized by the existing focus/background observer.
        dialog.addNotify()
        applyDesktopWindowAppearance(dialog, colors.surface.toArgb(), colors.onSurface.toArgb(), colors.surface.luminance() < .5f)
        setPlatformScreenCaptureProtection(dialog, protected)
        dialog.isVisible = true
        onDispose { detach(); retire() }
    }
}

internal fun createDesktopToolDialog(owner: java.awt.Window): JDialog = JDialog(owner).apply {
    isModal = false
    defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
    minimumSize = Dimension(600, 420)
    iconImages = DesktopMonicaIcon.sizes
}
