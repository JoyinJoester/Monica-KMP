package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Shared containment for desktop identities, reading panes and connected controls. */
internal object DesktopExpressive {
    val pane = RoundedCornerShape(28.dp)
    val identity = RoundedCornerShape(topStart = 28.dp, topEnd = 12.dp, bottomEnd = 28.dp, bottomStart = 12.dp)
    val badge = RoundedCornerShape(topStart = 20.dp, topEnd = 8.dp, bottomEnd = 20.dp, bottomStart = 8.dp)
}
