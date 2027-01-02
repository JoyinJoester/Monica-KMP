package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.interaction.collectIsFocusedAsState
import com.monicapass.kmp.ui.components.selectionBadgeShape
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.KmpBuildInfo
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ConnectedFieldEdges
import com.monicapass.kmp.ui.components.LocalConnectedFieldEdges
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun visibleSettingsGroups(state: VaultAppState, query: String): List<Pair<org.jetbrains.compose.resources.StringResource, List<SettingsPage>>> {
    val groups = listOf(
        Res.string.settings_group_security to listOfNotNull(
            SettingsPage.SECURITY,
            SettingsPage.SCREENSHOT_PROTECTION,
            SettingsPage.PERMISSIONS,
            SettingsPage.PASSKEY.takeUnless { isDesktopUi },
            SettingsPage.CLI_CENTER.takeIf { isDesktopUi },
        ),
        Res.string.settings_group_data to listOfNotNull(
            SettingsPage.DATA,
            SettingsPage.EXTENSIONS.takeIf { isDesktopUi },
            SettingsPage.AUTOFILL,
            SettingsPage.CATEGORIES.takeUnless { isDesktopUi },
            SettingsPage.COMMON_ACCOUNTS,
            SettingsPage.TRASH,
            SettingsPage.QUICK_SETUP.takeIf { isDesktopUi },
        ),
        Res.string.settings_group_appearance to listOf(
            SettingsPage.THEME,
            SettingsPage.COLOR_SCHEME,
            SettingsPage.INTERFACE_SCALE,
            SettingsPage.LANGUAGE,
            SettingsPage.NAVIGATION,
            SettingsPage.PAGE_CUSTOMIZATION,
        ),
        Res.string.settings_group_about to listOf(SettingsPage.ABOUT),
        Res.string.settings_group_developer to listOfNotNull(
            SettingsPage.QUICK_SETUP.takeUnless { isDesktopUi },
            SettingsPage.DEVELOPER,
        ),
    )
    val normalized = query.trim()
    return groups.map { (title, pages) ->
        val visiblePages = pages.filter { page ->
            normalized.isBlank() || stringResource(page.label).contains(normalized, ignoreCase = true) ||
                settingsPageDescription(page, state).contains(normalized, ignoreCase = true) ||
                settingsPageSearchKeywords(page).contains(normalized, ignoreCase = true)
        }
        title to visiblePages
    }
}

@Composable
internal fun SettingsOverview(
    groups: List<Pair<org.jetbrains.compose.resources.StringResource, List<SettingsPage>>>,
    state: VaultAppState,
    query: String,
    onSelect: (SettingsPage) -> Unit,
    enabled: Boolean = true,
    selected: SettingsPage? = null,
    wideLayout: Boolean = isDesktopUi,
) {
    val trashCount = state.entries.count { it.isDeleted } + state.secureItems.count { it.isDeleted }
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        val normalized = query.trim()
        var visibleCount = 0
        var visibleGroupIndex = 0
        groups.forEach { (title, visiblePages) ->
            if (visiblePages.isNotEmpty()) {
                val isFirstGroup = visibleGroupIndex == 0
                visibleGroupIndex++
                visibleCount += visiblePages.size
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isDesktopUi) FontWeight.SemiBold else FontWeight.Medium,
                    color = colors.primary,
                    modifier = Modifier
                        .padding(
                            top = if (isDesktopUi) (if (isFirstGroup) 8.dp else 18.dp) else 16.dp,
                            start = if (isDesktopUi) (if (wideLayout) 16.dp else 20.dp) else 16.dp,
                            end = 16.dp,
                            bottom = 8.dp,
                        )
                        .semantics { heading() },
                )
                if (isDesktopUi) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (wideLayout) 12.dp else 16.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        visiblePages.forEachIndexed { index, page ->
                            val isSelected = page == selected
                            val screenshotWarning =
                                page == SettingsPage.SCREENSHOT_PROTECTION && !state.screenshotProtectionEnabled
                            val warningTint = if (isSelected) {
                                colors.error
                            } else {
                                lerp(colors.onSurfaceVariant, colors.error, 0.8f)
                            }
                            val csvSource = passwordCsvSource(normalized).takeIf { page == SettingsPage.DATA }
                            SettingsOverviewItem(
                                index = index,
                                count = visiblePages.size,
                                icon = settingsPageIcon(page),
                                title = when {
                                    csvSource != null -> stringResource(Res.string.import_data_select_type) + " · " + csvSource
                                    page == SettingsPage.DATA && state.providers.available && normalized.equals("WebDAV", ignoreCase = true) ->
                                        stringResource(Res.string.webdav_backup)
                                    else -> stringResource(page.label)
                                },
                                subtitle = settingsPageDescription(page, state),
                                onClick = { onSelect(if (csvSource != null) SettingsPage.IMPORT else page) },
                                enabled = enabled,
                                selected = isSelected,
                                checked = state.screenshotProtectionEnabled.takeIf {
                                    page == SettingsPage.SCREENSHOT_PROTECTION && normalized.isEmpty() && !isSelected
                                },
                                onCheckedChange = state::updateScreenshotProtectionEnabled,
                                badgeText = if (page == SettingsPage.TRASH && trashCount > 0) trashCount.toString() else null,
                                compactDirectory = true,
                                iconTint = warningTint.takeIf { screenshotWarning },
                            )
                        }
                    }
                } else {
                    visiblePages.forEachIndexed { index, page ->
                        SettingsOverviewItem(
                            index = index,
                            count = visiblePages.size,
                            icon = settingsPageIcon(page),
                            title = stringResource(page.label),
                            subtitle = settingsPageDescription(page, state),
                            onClick = { onSelect(page) },
                            enabled = enabled,
                            selected = page == selected,
                            checked = state.screenshotProtectionEnabled.takeIf { page == SettingsPage.SCREENSHOT_PROTECTION },
                            onCheckedChange = state::updateScreenshotProtectionEnabled,
                        )
                    }
                }
            }
        }
        if (visibleCount == 0) {
            SecondarySettingsEmpty(
                text = stringResource(Res.string.settings_no_match),
                icon = MonicaIcons.Action.search,
                subtitle = stringResource(Res.string.settings_search_empty_hint),
                modifier = Modifier.padding(
                    horizontal = if (isDesktopUi) (if (wideLayout) 12.dp else 16.dp) else 0.dp,
                    vertical = if (isDesktopUi) 12.dp else 0.dp,
                ),
            )
        }
        if (isDesktopUi) {
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    badgeText: String? = null,
    compactDirectory: Boolean = false,
    iconTint: Color? = null,
    subtitleColor: Color? = null,
) {
    if (checked != null && !compactDirectory) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp)) {
            CompositionLocalProvider(LocalConnectedFieldEdges provides ConnectedFieldEdges(index == 0, index == count - 1)) {
                SettingsControlRow(icon, title, subtitle, enabled = enabled, checked = checked, onCheckedChange = onCheckedChange)
            }
        }
        return
    }
    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        val interactionSource = remember { MutableInteractionSource() }
        val hovered by interactionSource.collectIsHoveredAsState()
        val focused by interactionSource.collectIsFocusedAsState()
        val motion = desktopMotionEnabled()
        val targetContainer = when {
            selected -> colors.secondaryContainer
            (hovered || focused) && enabled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        }
        val animatedContainer by animateColorAsState(
            targetValue = targetContainer,
            animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
            label = "desktop_settings_index_container",
        )
        val containerColor = if (motion) animatedContainer else targetContainer
        val targetInnerRadius = if (selected) 14.dp else 4.dp
        val animatedInnerRadius by animateDpAsState(
            targetValue = targetInnerRadius,
            animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
            label = "desktop_settings_index_radius",
        )
        val innerRadius = if (motion) animatedInnerRadius else targetInnerRadius
        val shape = connectedRowShape(index == 0, index == count - 1, inner = innerRadius)
        val targetIconColor = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            iconTint != null -> iconTint
            selected -> colors.onPrimary
            else -> colors.primary
        }
        val titleColor = when {
            !enabled -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.onSecondaryContainer
            else -> colors.onSurface
        }
        val targetSubtitleColor = when {
            !enabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
            subtitleColor != null -> subtitleColor
            selected -> colors.onSecondaryContainer.copy(alpha = 0.82f)
            else -> colors.onSurfaceVariant
        }
        val animatedSubtitleColor by animateColorAsState(
            targetValue = targetSubtitleColor,
            animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
            label = "desktop_settings_index_subtitle",
        )
        val resolvedSubtitleColor = if (motion) animatedSubtitleColor else targetSubtitleColor
        Surface(
            shape = shape,
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (compactDirectory) 44.dp else 60.dp)
                    .hoverable(interactionSource, enabled = enabled)
                    .rowMarker(interactionSource, enabled = enabled)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onClick,
                    )
                    .semantics { if (selected) semanticsSelected = true }
                    .padding(
                        horizontal = 10.dp,
                        vertical = if (checked != null) 0.dp else if (compactDirectory) 6.dp else 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = selectionBadgeShape(selected || focused),
                    color = if (selected && enabled && iconTint == null) colors.primary else Color.Transparent,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = targetIconColor)
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = if (compactDirectory) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compactDirectory && subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = resolvedSubtitleColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (checked != null) {
                    androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
                        modifier = Modifier.semantics { contentDescription = title })
                }
                if (!badgeText.isNullOrBlank()) {
                    Badge(
                        containerColor = if (selected) colors.primary else colors.surfaceContainerHighest,
                        contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    ) {
                        Text(badgeText, maxLines = 1, softWrap = false)
                    }
                }
                if (!compactDirectory) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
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
        iconTint != null -> iconTint
        else -> colors.primary
    }
    val titleColor = if (selected) colors.onPrimaryContainer else colors.onSurface
    val resolvedSubtitleColor = subtitleColor ?: if (selected) colors.onPrimaryContainer.copy(alpha = 0.78f) else colors.onSurfaceVariant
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
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = resolvedSubtitleColor)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = chevronColor, modifier = Modifier.size(20.dp))
        }
    }
}
internal fun settingsPageIcon(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.SCREENSHOT_PROTECTION -> MonicaIcons.Field.security
    SettingsPage.THEME -> MonicaIcons.Settings.palette
    SettingsPage.COLOR_SCHEME -> Icons.Default.Colorize
    SettingsPage.CUSTOM_COLOR -> MonicaIcons.Settings.palette
    SettingsPage.LANGUAGE -> MonicaIcons.Field.website
    SettingsPage.NAVIGATION -> Icons.Default.ViewWeek
    SettingsPage.PAGE_CUSTOMIZATION -> MonicaIcons.Settings.tune
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> MonicaIcons.Action.list
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> MonicaIcons.Action.grid
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> MonicaIcons.Navigation.authenticator
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> MonicaIcons.Action.edit
    SettingsPage.ICON_SETTINGS -> MonicaIcons.Field.key
    SettingsPage.ABOUT -> MonicaIcons.Settings.info
    SettingsPage.DEVELOPER -> MonicaIcons.Action.code
    SettingsPage.COMMON_ACCOUNTS -> MonicaIcons.Field.account
    SettingsPage.INTERFACE_SCALE -> MonicaIcons.Settings.tune
    SettingsPage.QUICK_SETUP -> MonicaIcons.Settings.quickSetup
    SettingsPage.CATEGORIES -> MonicaIcons.Action.folder
    SettingsPage.PERMISSIONS -> MonicaIcons.Settings.permissions
    SettingsPage.PASSKEY -> MonicaIcons.Navigation.passkey
    SettingsPage.SECURITY -> MonicaIcons.Navigation.passwords
    SettingsPage.AUTOFILL -> MonicaIcons.Field.key
    SettingsPage.EXTENSIONS -> Icons.Default.Extension
    SettingsPage.CLI_CENTER -> MonicaIcons.Action.link
    SettingsPage.DATA -> MonicaIcons.Action.sync
    SettingsPage.IMPORT -> MonicaIcons.Action.importFile
    SettingsPage.EXPORT -> MonicaIcons.Action.exportFile
    SettingsPage.TRASH -> MonicaIcons.Action.delete
}
@Composable
internal fun settingsPageDescription(page: SettingsPage, state: VaultAppState): String = when (page) {
    SettingsPage.SCREENSHOT_PROTECTION -> stringResource(if (state.screenshotProtectionEnabled) Res.string.screenshot_protection_enabled else Res.string.screenshot_protection_disabled)
    SettingsPage.THEME -> if (state.oledPureBlackEnabled) {
        "${themeModeLabel(state.themeMode)} · ${stringResource(Res.string.oled_pure_black)}"
    } else {
        themeModeLabel(state.themeMode)
    }
    SettingsPage.COLOR_SCHEME -> colorSchemeLabel(state.colorScheme)
    SettingsPage.CUSTOM_COLOR -> stringResource(Res.string.local_settings_custom_color_summary)
    SettingsPage.LANGUAGE -> languageDisplayName(state.language)
    SettingsPage.NAVIGATION -> stringResource(Res.string.local_settings_navigation_summary)
    SettingsPage.PAGE_CUSTOMIZATION -> stringResource(Res.string.local_settings_customization_summary)
    SettingsPage.PASSWORD_LIST_CUSTOMIZATION -> stringResource(Res.string.kmp_ui_choose_the_filters_and_category_shortcuts_above_the_password_list)
    SettingsPage.PASSWORD_CARD_CUSTOMIZATION -> stringResource(Res.string.local_settings_password_card_summary)
    SettingsPage.AUTHENTICATOR_CARD_CUSTOMIZATION -> stringResource(Res.string.local_settings_authenticator_card_summary)
    SettingsPage.PASSWORD_FIELD_CUSTOMIZATION -> stringResource(Res.string.local_settings_password_field_summary)
    SettingsPage.ICON_SETTINGS -> stringResource(Res.string.local_settings_icon_summary)
    SettingsPage.ABOUT -> "v${KmpBuildInfo.VERSION_NAME} · ${stringResource(Res.string.local_settings_about_summary)}"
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
    SettingsPage.EXTENSIONS -> stringResource(Res.string.plugin_summary)
    SettingsPage.CLI_CENTER -> stringResource(Res.string.cli_center_desc)
    SettingsPage.DATA -> stringResource(Res.string.sync_backup_description)
    SettingsPage.IMPORT, SettingsPage.EXPORT -> stringResource(Res.string.local_settings_data_summary)
    SettingsPage.TRASH -> stringResource(Res.string.local_settings_trash_count, state.entries.count { it.isDeleted } + state.secureItems.count { it.isDeleted })
}
private val csvSources = listOf("Monica", "KeePass", "Bitwarden", "Bitwarden Authenticator", "Proton Pass", "Chrome", "Password Keyboard")

internal fun passwordCsvSource(query: String): String? {
    if (query.equals("1Password", true) || query.equals("1PUX", true)) return "1Password (1PUX)"
    return csvSources.firstOrNull { source ->
        query.equals("$source CSV", true) || (source !in listOf("Monica", "KeePass", "Bitwarden") && query.equals(source, true))
    }
}

internal fun settingsPageSearchKeywords(page: SettingsPage): String = when (page) {
    SettingsPage.PAGE_CUSTOMIZATION -> "密码列表 快捷筛选 分类入口 密码卡片 堆叠 分组 网站匹配 验证器卡片 进度条 预设字段 自定义字段 图标"
    SettingsPage.SECURITY -> "auto lock clipboard biometric Windows Hello recovery master password 自动锁定 剪贴板 生物识别 指纹 密保 主密码"
    SettingsPage.SCREENSHOT_PROTECTION -> "screenshot screen capture 截图 截屏 录屏 屏幕保护"
    SettingsPage.PERMISSIONS -> "QR scanner SSH app discovery 二维码 扫描 SSH 应用发现 设备能力"
    SettingsPage.EXTENSIONS -> "Lua Luau JSON plugins extensions 插件 扩展 拓展 卡包模板"
    SettingsPage.CLI_CENTER -> "AI MCP Claude Code Cursor Codex VS Code CLI proxy token model API GitHub GitLab OpenAI Anthropic 人工智能 智能体 令牌 代理 客户端 授权 模型"
    SettingsPage.DATA -> "database connections sync import export backup restore KeePass KDBX MDBX Bitwarden Vaultwarden WebDAV Monica Android ZIP JSON CSV 1Password 1PUX Aegis Stratum Google Authenticator Steam maFile 数据库 连接 同步 文件夹 导入 导出 备份 恢复 " +
        csvSources.joinToString(" ") { "$it CSV" }
    SettingsPage.NAVIGATION -> "Dock sidebar navigation 侧栏 侧边栏 导航栏 底部导航 排序 显示页面"
    SettingsPage.COLOR_SCHEME -> "配色 种子色 自定义颜色"
    SettingsPage.CUSTOM_COLOR -> "主色 次色 第三色 中性色 HCT HSV 十六进制"
    else -> ""
}
