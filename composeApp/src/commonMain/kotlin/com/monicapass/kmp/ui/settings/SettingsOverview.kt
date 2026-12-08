package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.components.ConnectedFieldEdges
import com.monicapass.kmp.ui.components.LocalConnectedFieldEdges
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
        Res.string.settings_group_security to listOfNotNull(
            SettingsPage.SECURITY,
            SettingsPage.SCREENSHOT_PROTECTION,
            SettingsPage.PERMISSIONS,
            SettingsPage.PASSKEY.takeUnless { isDesktopUi },
            SettingsPage.CLI_CENTER.takeIf { isDesktopUi },
        ),
        Res.string.settings_group_data to listOfNotNull(
            SettingsPage.QUICK_SETUP.takeIf { isDesktopUi },
            SettingsPage.DATA,
            SettingsPage.AUTOFILL,
            SettingsPage.CATEGORIES.takeUnless { isDesktopUi },
            SettingsPage.COMMON_ACCOUNTS,
            SettingsPage.TRASH,
        ),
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
                style = if (isDesktopUi) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(
                    top = if (isDesktopUi) 14.dp else 16.dp,
                    start = if (isDesktopUi) 20.dp else 16.dp,
                    end = 16.dp,
                    bottom = if (isDesktopUi) 6.dp else 8.dp,
                ),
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
                    checked = state.screenshotProtectionEnabled.takeIf { page == SettingsPage.SCREENSHOT_PROTECTION && !isDesktopUi },
                    onCheckedChange = state::updateScreenshotProtectionEnabled,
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
    checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {},
) {
    if (checked != null) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp)) {
            CompositionLocalProvider(LocalConnectedFieldEdges provides ConnectedFieldEdges(index == 0, index == count - 1)) {
                SettingsControlRow(icon, title, subtitle, enabled = enabled, checked = checked, onCheckedChange = onCheckedChange)
            }
        }
        return
    }
    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        androidx.compose.material3.NavigationDrawerItem(
            selected = selected,
            onClick = { if (enabled) onClick() },
            shape = RoundedCornerShape(14.dp),
            colors = androidx.compose.material3.NavigationDrawerItemDefaults.colors(
                selectedContainerColor = colors.secondaryContainer,
                selectedIconColor = colors.onSecondaryContainer,
                selectedTextColor = colors.onSecondaryContainer,
                unselectedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                unselectedIconColor = colors.onSurfaceVariant,
                unselectedTextColor = colors.onSurface,
            ),
            label = {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            icon = { Icon(icon, null, Modifier.size(20.dp)) },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp)
                .then(if (enabled) Modifier else Modifier.semantics { disabled() }),
        )
        return
    }
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val outer = if (isDesktopUi) 28.dp else 24.dp
    val inner = if (isDesktopUi) 6.dp else 4.dp
    val motion = desktopMotionEnabled()
    val targetContainer = when {
            selected -> colors.primaryContainer
            isDesktopUi && hovered && enabled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerLow
        }
    val animatedContainer by animateColorAsState(
        targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "settings_overview_container",
    )
    val containerColor = if (motion) animatedContainer else targetContainer
    val badgeContainer = when {
        selected -> colors.primary
        else -> if (isDesktopUi) colors.secondaryContainer else colors.surfaceContainerHigh
    }
    val badgeIcon = when {
        selected -> colors.onPrimary
        else -> colors.primary
    }
    val titleColor = if (selected) colors.onPrimaryContainer else colors.onSurface
    val subtitleColor = if (selected) colors.onPrimaryContainer.copy(alpha = 0.78f) else colors.onSurfaceVariant
    val chevronColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant

    Card(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 1.dp)
            .hoverable(interactionSource, enabled = enabled),
        shape = RoundedCornerShape(
            topStart = if (index == 0) outer else inner,
            topEnd = if (index == 0) outer else inner,
            bottomStart = if (index == count - 1) outer else inner,
            bottomEnd = if (index == count - 1) outer else inner,
        ),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (isDesktopUi) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = if (isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopExpressive.badge else RoundedCornerShape(12.dp),
                color = badgeContainer,
                contentColor = badgeIcon,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = titleColor,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = chevronColor, modifier = Modifier.size(20.dp))
        }
    }
}
internal fun settingsPageIcon(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.SCREENSHOT_PROTECTION -> MonicaIcons.Settings.shield
    SettingsPage.THEME -> MonicaIcons.Settings.brightnessAuto
    SettingsPage.COLOR_SCHEME -> MonicaIcons.Settings.palette
    SettingsPage.CUSTOM_COLOR -> MonicaIcons.Settings.palette
    SettingsPage.LANGUAGE -> MonicaIcons.Field.website
    SettingsPage.NAVIGATION -> MonicaIcons.Navigation.home
    SettingsPage.PAGE_CUSTOMIZATION -> MonicaIcons.Settings.tune
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> MonicaIcons.Action.list
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> MonicaIcons.Navigation.authenticator
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> MonicaIcons.Action.edit
    SettingsPage.ICON_SETTINGS -> MonicaIcons.Field.key
    SettingsPage.ABOUT -> MonicaIcons.Settings.info
    SettingsPage.DEVELOPER -> MonicaIcons.Settings.terminal
    SettingsPage.COMMON_ACCOUNTS -> MonicaIcons.Field.account
    SettingsPage.INTERFACE_SCALE -> MonicaIcons.Action.fullScreen
    SettingsPage.QUICK_SETUP -> MonicaIcons.Settings.quickSetup
    SettingsPage.CATEGORIES -> MonicaIcons.Action.folder
    SettingsPage.PERMISSIONS -> MonicaIcons.Settings.permissions
    SettingsPage.PASSKEY -> MonicaIcons.Navigation.passkey
    SettingsPage.SECURITY -> MonicaIcons.Navigation.passwords
    SettingsPage.AUTOFILL -> MonicaIcons.Field.key
    SettingsPage.CLI_CENTER -> MonicaIcons.Action.link
    SettingsPage.DATA -> MonicaIcons.Settings.storage
    SettingsPage.IMPORT -> MonicaIcons.Action.importFile
    SettingsPage.EXPORT -> MonicaIcons.Action.exportFile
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
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> stringResource(Res.string.kmp_ui_choose_the_filters_and_category_shortcuts_above_the_password_list)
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
    SettingsPage.PERMISSIONS -> listOf(stringResource(Res.string.local_settings_qr_scanner), stringResource(Res.string.local_settings_ssh_generation),
        stringResource(Res.string.local_settings_app_discovery)).joinToString(" · ")
    SettingsPage.PASSKEY -> stringResource(Res.string.local_settings_passkey_metadata_count, state.passkeys.size)
    SettingsPage.SECURITY -> stringResource(Res.string.master_password_and_locking_description)
    SettingsPage.AUTOFILL -> if (state.browserBridgeCapability.available) stringResource(Res.string.local_settings_bridge_available) else stringResource(Res.string.local_settings_autofill_summary)
    SettingsPage.CLI_CENTER -> stringResource(Res.string.cli_center_desc)
    SettingsPage.DATA -> stringResource(Res.string.sync_backup_description)
    SettingsPage.IMPORT, SettingsPage.EXPORT -> stringResource(Res.string.local_settings_data_summary)
    SettingsPage.TRASH -> stringResource(Res.string.local_settings_trash_count, state.entries.count { it.isDeleted } + state.secureItems.count { it.isDeleted })
}
internal fun settingsPageSearchKeywords(page: SettingsPage): String = when (page) {
    SettingsPage.PAGE_CUSTOMIZATION -> "密码列表 快捷筛选 分类入口 密码卡片 堆叠 分组 网站匹配 验证器卡片 进度条 预设字段 自定义字段 图标"
    SettingsPage.SECURITY -> "auto lock clipboard biometric Windows Hello recovery master password 自动锁定 剪贴板 生物识别 指纹 密保 主密码"
    SettingsPage.SCREENSHOT_PROTECTION -> "screenshot screen capture 截图 截屏 录屏 屏幕保护"
    SettingsPage.PERMISSIONS -> "QR scanner SSH app discovery 二维码 扫描 SSH 应用发现 设备能力"
    SettingsPage.CLI_CENTER -> "CLI MCP proxy token model API GitHub GitLab OpenAI Anthropic 令牌 代理 客户端 授权 模型"
    SettingsPage.DATA -> "database connections sync import export backup restore KeePass KDBX MDBX Bitwarden Vaultwarden WebDAV Monica Android JSON CSV 数据库 连接 同步 文件夹 导入 导出 备份 恢复"
    SettingsPage.NAVIGATION -> "底部导航 排序 显示页面"
    SettingsPage.COLOR_SCHEME -> "配色 种子色 自定义颜色"
    SettingsPage.CUSTOM_COLOR -> "主色 次色 第三色 中性色 HCT HSV 十六进制"
    else -> ""
}
