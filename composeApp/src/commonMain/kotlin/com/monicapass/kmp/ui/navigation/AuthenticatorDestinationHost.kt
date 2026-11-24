package com.monicapass.kmp.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.ui.secondary.PasskeyVaultScreen

@Composable
internal fun AuthenticatorDestinationHost(state: VaultAppState, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = state.currentDestination == VaultDestination.PASSKEY,
        modifier = modifier,
        transitionSpec = {
            if (targetState) (slideInFromRight() togetherWith parallaxExitToLeft()).using(SizeTransform(clip = false))
            else (parallaxEnterFromLeft() togetherWith slideOutToRight()).using(SizeTransform(clip = false))
        },
        label = "authenticator_passkey_switch",
    ) { passkeys ->
        if (passkeys) PasskeyVaultScreen(state, Modifier.fillMaxSize())
        else AuthenticatorVaultScreen(state, Modifier.fillMaxSize())
    }
}
