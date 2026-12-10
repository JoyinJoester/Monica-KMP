package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LanguageSelectionDialog(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.language)) },
        text = {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).selectableGroup().testTag("language_options"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(VaultLanguage.entries, key = { it.name }) { language ->
                    LanguageOptionRow(
                        language = language,
                        selected = language == currentLanguage,
                        onClick = { onLanguageSelected(language) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ok))
            }
        },
    )
}

@Composable
internal fun LanguageSettingsContent(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
) {
    val entries = VaultLanguage.entries
    SettingsSectionCard(title = stringResource(Res.string.language)) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(if (isDesktopUi) 2.dp else 8.dp)) {
            entries.forEachIndexed { index, language ->
                val shape = if (isDesktopUi) {
                    RoundedCornerShape(
                        topStart = if (index == 0) 18.dp else 4.dp,
                        topEnd = if (index == 0) 18.dp else 4.dp,
                        bottomStart = if (index == entries.lastIndex) 18.dp else 4.dp,
                        bottomEnd = if (index == entries.lastIndex) 18.dp else 4.dp,
                    )
                } else {
                    RoundedCornerShape(16.dp)
                }
                LanguageOptionRow(
                    language = language,
                    selected = language == currentLanguage,
                    onClick = { onLanguageSelected(language) },
                    shape = shape,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LanguageOptionRow(
    language: VaultLanguage,
    selected: Boolean,
    onClick: () -> Unit,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val targetColor = when {
        selected -> colors.secondaryContainer
        desktop && hovered -> colors.surfaceContainerHigh
        desktop -> colors.surfaceContainerLowest
        else -> colors.surfaceContainerLow
    }
    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "language_row_bg",
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .hoverable(interactionSource)
            .testTag("language_option_${language.name}"),
        shape = shape,
        color = if (motion) animatedColor else targetColor,
        border = when {
            selected -> BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.55f))
            desktop -> desktopCardBorder()
            else -> null
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
            )
            Text(
                languageDisplayName(language),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            )
            if (selected) {
                Icon(MonicaIcons.Action.check, contentDescription = null, tint = colors.primary)
            }
        }
    }
}

@Composable
internal fun languageDisplayName(language: VaultLanguage): String = stringResource(
    when (language) {
        VaultLanguage.SYSTEM -> Res.string.language_system
        VaultLanguage.ENGLISH -> Res.string.language_english
        VaultLanguage.CHINESE -> Res.string.language_chinese_simplified
        VaultLanguage.VIETNAMESE -> Res.string.language_vietnamese
        VaultLanguage.JAPANESE -> Res.string.language_japanese
        VaultLanguage.RUSSIAN -> Res.string.language_russian
        VaultLanguage.CLASSICAL_CHINESE -> Res.string.language_classical_chinese_native
        VaultLanguage.KOREAN -> Res.string.language_korean
        VaultLanguage.GERMAN -> Res.string.language_german
        VaultLanguage.SPANISH -> Res.string.language_spanish
        VaultLanguage.FRENCH -> Res.string.language_french
        VaultLanguage.POLISH -> Res.string.language_polish
        VaultLanguage.TRADITIONAL_CHINESE -> Res.string.language_chinese_traditional
        VaultLanguage.TRADITIONAL_CHINESE_TAIWAN -> Res.string.language_chinese_traditional_taiwan
        VaultLanguage.ITALIAN -> Res.string.language_italian
        VaultLanguage.PORTUGUESE_PORTUGAL -> Res.string.language_portuguese_portugal
        VaultLanguage.PORTUGUESE_BRAZIL -> Res.string.language_portuguese_brazil
        VaultLanguage.INDONESIAN -> Res.string.language_indonesian
        VaultLanguage.TURKISH -> Res.string.language_turkish
        VaultLanguage.ARABIC -> Res.string.language_arabic
    },
)
