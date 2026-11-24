package com.monicapass.kmp.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

internal data class ConnectedFieldEdges(val first: Boolean, val last: Boolean)
internal val LocalConnectedFieldEdges = staticCompositionLocalOf<ConnectedFieldEdges?> { null }

/** Matches Android's explicit field groups; helpers and validation text remain outside the outline. */
@Composable
internal fun ConnectedFieldGroup(vararg fields: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val parent = LocalConnectedFieldEdges.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        fields.forEachIndexed { index, field ->
            CompositionLocalProvider(LocalConnectedFieldEdges provides ConnectedFieldEdges(
                index == 0 && parent?.first != false,
                index == fields.lastIndex && parent?.last != false,
            )) { field() }
        }
    }
}

@Composable
internal fun connectedFieldShape(fallback: Shape): Shape {
    val edges = LocalConnectedFieldEdges.current ?: return fallback
    return RoundedCornerShape(
        topStart = if (edges.first) 24.dp else 4.dp, topEnd = if (edges.first) 24.dp else 4.dp,
        bottomStart = if (edges.last) 24.dp else 4.dp, bottomEnd = if (edges.last) 24.dp else 4.dp,
    )
}
