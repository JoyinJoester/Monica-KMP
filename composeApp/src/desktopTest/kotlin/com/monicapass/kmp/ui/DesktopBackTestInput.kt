package com.monicapass.kmp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** Compose 1.13's AWT mediator translates Escape into navigation events.
 * The raster test host bypasses that mediator when injecting node key events.
 */
internal class DesktopBackTestInput : NavigationEventInput() {
    @Composable fun Install() {
        val dispatcher = requireNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
        DisposableEffect(dispatcher) {
            dispatcher.addInput(this@DesktopBackTestInput)
            onDispose { dispatcher.removeInput(this@DesktopBackTestInput) }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    fun pressEscape(test: ComposeUiTest) { test.runOnIdle { dispatchOnBackCompleted() } }
}
