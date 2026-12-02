package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.mutableStateOf

/** Non-sensitive navigation owned above the desktop wide/compact layout boundary. */
internal class SettingsNavigationState {
    val page = mutableStateOf<SettingsPage?>(null)
    val history = mutableStateOf<List<SettingsPage>>(emptyList())
    val query = mutableStateOf("")
    val scrollStates = mutableMapOf<SettingsPage?, ScrollState>()

    fun clear() {
        page.value = null
        history.value = emptyList()
        query.value = ""
        scrollStates.clear()
    }
}
