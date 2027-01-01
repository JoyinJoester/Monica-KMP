package com.monicapass.kmp.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.monica
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun MonicaBrandIcon(modifier: Modifier = Modifier) {
    Image(painterResource(Res.drawable.monica), contentDescription = null, modifier = modifier)
}
