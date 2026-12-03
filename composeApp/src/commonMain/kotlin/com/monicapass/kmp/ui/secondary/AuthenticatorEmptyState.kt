package com.monicapass.kmp.ui.secondary

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AuthenticatorEmptyState(modifier: Modifier = Modifier) {
    ExpressiveEmptyState(
        icon = MonicaIcons.Navigation.authenticator,
        title = stringResource(Res.string.no_authenticators_title),
        description = stringResource(Res.string.no_authenticators_description),
        polygon = ExpressiveShapeTokens.Sunny,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier,
    )
}
