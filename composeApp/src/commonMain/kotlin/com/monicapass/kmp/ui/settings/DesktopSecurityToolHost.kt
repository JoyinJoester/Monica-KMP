package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.desktop.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopSecurityToolHost(state: VaultAppState, resumed: Boolean) {
    val tool = state.desktopSecurityTool
    val version = state.desktopSessionVersion
    if (!tool.isOpenFor(state.isUnlocked, version)) return
    DesktopToolWindow(stringResource(Res.string.security_analysis), state.screenshotProtectionEnabled, state.interfaceScalePercent,
        tool::close, tool::attachNative) { activateMain ->
        DesktopSecurityToolContent(state, version, resumed, activateMain)
    }
}

@Composable
internal fun DesktopSecurityToolContent(state: VaultAppState, version: Long, resumed: Boolean, activateMain: () -> Unit) {
    val tool = state.desktopSecurityTool
    MonicaResourceProvider(state.language) {
            DesktopCommandHost(enabled = resumed && tool.isOpenFor(state.isUnlocked, version)) {
                RegisterDesktopCommand(DesktopCommand.LOCK, state.isUnlocked, state::lock)
                Surface(Modifier.fillMaxSize()) {
                    if (!resumed || !tool.isOpenFor(state.isUnlocked, version)) Box(Modifier.fillMaxSize())
                    else SecurityAnalysisScreen(state.passwordSecurityReport, tool::close, { id ->
                        activateMain()
                        state.desktopWorkspace.requestLeave {
                            if (tool.isOpenFor(state.isUnlocked, version) && state.entries.any { it.id == id }) {
                                state.selectDestination(VaultDestination.PASSWORDS)
                                state.select(id)
                            }
                        }
                    }, desktopLayout = true, onWindowAction = {
                        activateMain()
                        state.desktopWorkspace.requestLeave {
                            if (tool.isOpenFor(state.isUnlocked, version)) {
                                tool.close()
                                state.openSettingsPage("SECURITY_ANALYSIS")
                            }
                        }
                    }, windowActionLabel = stringResource(Res.string.desktop_tool_dock), onLock = state::lock)
                }
            }
        }
}
