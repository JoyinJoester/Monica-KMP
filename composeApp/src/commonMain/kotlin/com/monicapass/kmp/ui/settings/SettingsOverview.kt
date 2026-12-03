package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
internal fun SettingsOverview(
    state: VaultAppState,
    query: String,
    onSelect: (SettingsPage) -> Unit,
    enabled: Boolean = true,
    selected: SettingsPage? = null,
) {
    Column {
    val groups = listOf(
        Res.string.settings_group_security to listOf(SettingsPage.SECURITY, SettingsPage.SCREENSHOT_PROTECTION, SettingsPage.PERMISSIONS, SettingsPage.PASSKEY),
        Res.string.settings_group_data to listOfNotNull(SettingsPage.QUICK_SETUP.takeIf { isDesktopUi }, SettingsPage.DATA,
            SettingsPage.AUTOFILL, SettingsPage.CATEGORIES, SettingsPage.COMMON_ACCOUNTS, SettingsPage.TRASH),
        Res.string.settings_group_appearance to listOf(SettingsPage.THEME, SettingsPage.COLOR_SCHEME, SettingsPage.INTERFACE_SCALE, SettingsPage.LANGUAGE, SettingsPage.NAVIGATION, SettingsPage.PAGE_CUSTOMIZATION),
        Res.string.settings_group_about to listOf(SettingsPage.ABOUT),
        Res.string.settings_group_developer to listOfNotNull(SettingsPage.QUICK_SETUP.takeUnless { isDesktopUi }, SettingsPage.DEVELOPER),
    )
    val normalized = query.trim()
    var visibleCount = 0
    groups.forEach { (title, pages) ->
        val visiblePages = pages.filter { page ->
            normalized.isBlank() || stringResource(page.label).contains(normalized, ignoreCase = true) ||
                settingsPageDescription(page, state).contains(normalized, ignoreCase = true) ||
                settingsPageSearchKeywords(page).contains(normalized, ignoreCase = true)
        }
        if (visiblePages.isNotEmpty()) {
            visibleCount += visiblePages.size
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 16.dp, start = 16.dp, bottom = 8.dp),
            )
            visiblePages.forEachIndexed { index, page ->
                SettingsOverviewItem(
                    index = index,
                    count = visiblePages.size,
                    icon = settingsPageIcon(page),
                    title = stringResource(page.label),
                    subtitle = if (page == SettingsPage.LANGUAGE) {
                        languageDisplayName(state.language)
                    } else {
                        settingsPageDescription(page, state)
                    },
                    onClick = { onSelect(page) },
                    enabled = enabled,
                    selected = page == selected,
                )
            }
        }
    }
    if (visibleCount == 0) {
        SecondarySettingsEmpty(stringResource(Res.string.settings_no_match))
    }
    }
}
@Composable
internal fun SettingsOverviewItem(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        when {
            selected -> colors.primaryContainer
            isDesktopUi && hovered -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        },
        monicaFastEffectsSpec(), label = "settings_row_bg",
    )
    val borderColor by animateColorAsState(
        when {
            selected -> colors.primary.copy(alpha = 0.4f)
            isDesktopUi && hovered -> colors.outlineVariant.copy(alpha = 0.55f)
            else -> androidx.compose.ui.graphics.Color.Transparent
        },
        monicaFastEffectsSpec(), label = "settings_row_border",
    )
    Card(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactions,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp).desktopPointerHand(enabled),
        shape = RoundedCornerShape(
            topStart = if (index == 0) 24.dp else 4.dp,
            topEnd = if (index == 0) 24.dp else 4.dp,
            bottomStart = if (index == count - 1) 24.dp else 4.dp,
            bottomEnd = if (index == count - 1) 24.dp else 4.dp,
        ),
        border = BorderStroke(1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ExpressiveEmblem(
                polygon = ExpressiveShapeTokens.Squircle,
                activePolygon = ExpressiveShapeTokens.Cookie6,
                active = selected || (isDesktopUi && hovered),
                size = 38.dp,
                containerColor = if (selected) colors.primary else colors.secondaryContainer.copy(alpha = 0.72f),
                contentColor = if (selected) colors.onPrimary else colors.onSecondaryContainer,
            ) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}
internal fun settingsPageIcon(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.SCREENSHOT_PROTECTION -> MonicaIcons.Field.security
    SettingsPage.THEME -> MonicaIcons.Navigation.settings
    SettingsPage.COLOR_SCHEME -> MonicaIcons.Field.security
    SettingsPage.CUSTOM_COLOR -> MonicaIcons.Field.security
    SettingsPage.LANGUAGE -> MonicaIcons.Field.website
    SettingsPage.NAVIGATION -> MonicaIcons.Navigation.home
    SettingsPage.PAGE_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> MonicaIcons.Action.list
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> MonicaIcons.Navigation.authenticator
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> MonicaIcons.Action.edit
    SettingsPage.ICON_SETTINGS -> MonicaIcons.Field.key
    SettingsPage.ABOUT -> MonicaIcons.Field.website
    SettingsPage.DEVELOPER -> MonicaIcons.Field.security
    SettingsPage.COMMON_ACCOUNTS -> MonicaIcons.Field.account
    SettingsPage.INTERFACE_SCALE -> MonicaIcons.Action.fullScreen
    SettingsPage.QUICK_SETUP -> MonicaIcons.Navigation.settings
    SettingsPage.CATEGORIES -> MonicaIcons.Action.folder
    SettingsPage.PERMISSIONS -> MonicaIcons.Field.security
    SettingsPage.PASSKEY -> MonicaIcons.Navigation.passkey
    SettingsPage.SECURITY -> MonicaIcons.Navigation.passwords
    SettingsPage.AUTOFILL -> MonicaIcons.Field.key
    SettingsPage.DATA -> MonicaIcons.Action.importFile
    SettingsPage.TRASH -> MonicaIcons.Action.delete
}
@Composable
internal fun settingsPageDescription(page: SettingsPage, state: VaultAppState): String = when (page) {
    SettingsPage.SCREENSHOT_PROTECTION -> stringResource(if (state.screenshotProtectionEnabled) Res.string.screenshot_protection_enabled else Res.string.screenshot_protection_disabled)
    SettingsPage.THEME -> themeModeLabel(state.themeMode)
    SettingsPage.COLOR_SCHEME -> colorSchemeLabel(state.colorScheme)
    SettingsPage.CUSTOM_COLOR -> stringResource(Res.string.local_settings_custom_color_summary)
    SettingsPage.LANGUAGE -> state.language.preferenceValue
    SettingsPage.NAVIGATION -> stringResource(Res.string.local_settings_navigation_summary)
    SettingsPage.PAGE_CUSTOMIZATION -> stringResource(Res.string.local_settings_customization_summary)
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> stringResource(Res.string.local_settings_password_list_summary)
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> stringResource(Res.string.local_settings_password_card_summary)
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> stringResource(Res.string.local_settings_authenticator_card_summary)
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> stringResource(Res.string.local_settings_password_field_summary)
    SettingsPage.ICON_SETTINGS -> stringResource(Res.string.local_settings_icon_summary)
    SettingsPage.ABOUT -> stringResource(Res.string.local_settings_about_summary)
    SettingsPage.DEVELOPER -> stringResource(Res.string.local_settings_diagnostics_summary)
    SettingsPage.COMMON_ACCOUNTS -> stringResource(Res.string.common_account_templates_description)
    SettingsPage.INTERFACE_SCALE -> "${state.interfaceScalePercent}%"
    SettingsPage.QUICK_SETUP -> stringResource(quickSetupDescription)
    SettingsPage.CATEGORIES -> stringResource(Res.string.local_settings_categories_count, state.categoryRecords.size)
    SettingsPage.PERMISSIONS -> stringResource(Res.string.local_settings_capabilities_summary)
    SettingsPage.PASSKEY -> stringResource(Res.string.local_settings_passkey_metadata_count, state.passkeys.size)
    SettingsPage.SECURITY -> stringResource(Res.string.local_settings_security_summary)
    SettingsPage.AUTOFILL -> if (state.browserBridgeCapability.available) stringResource(Res.string.local_settings_bridge_available) else stringResource(Res.string.local_settings_autofill_summary)
    SettingsPage.DATA -> stringResource(Res.string.local_settings_data_summary)
    SettingsPage.TRASH -> stringResource(Res.string.local_settings_trash_count, state.entries.count { it.isDeleted } + state.secureItems.count { it.isDeleted })
}
internal fun settingsPageSearchKeywords(page: SettingsPage): String = when (page) {
    SettingsPage.PAGE_CUSTOMIZATION -> "密码列表 快捷筛选 聚合 添加菜单 密码卡片 堆叠 分组 网站匹配 验证器卡片 进度条 预设字段 自定义字段 图标"
    SettingsPage.SECURITY -> "auto lock clipboard biometric screenshot 自动锁定 剪贴板 生物识别 截图保护"
    SettingsPage.DATA -> "import export backup restore Monica Android JSON CSV 导入 导出 备份 恢复"
    SettingsPage.NAVIGATION -> "底部导航 排序 显示页面"
    SettingsPage.COLOR_SCHEME -> "配色 种子色 自定义颜色"
    SettingsPage.CUSTOM_COLOR -> "主色 次色 第三色 中性色 HCT HSV 十六进制"
    else -> ""
}
