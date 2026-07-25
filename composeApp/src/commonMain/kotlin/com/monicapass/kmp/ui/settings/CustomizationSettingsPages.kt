package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PresetCustomFieldPreference
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.PasswordEntryCard

private val passwordContentTypes = listOf(
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR,
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
)

private val passwordCardFields = listOf(
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME,
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE,
)

private val authenticatorCardFields = listOf(
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER,
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME,
)

@Composable
internal fun PageCustomizationOverviewContent(
    onOpenPasswordList: () -> Unit,
    onOpenPasswordCard: () -> Unit,
    onOpenAuthenticatorCard: () -> Unit,
    onOpenPasswordFields: () -> Unit,
    onOpenIcons: () -> Unit,
) {
    Text(
        text = "自定义页面布局与显示行为。这里的选项会直接写入当前加密保险库。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CustomizationNavigationCard(
        title = "密码列表自定义",
        subtitle = "调整聚合类型、添加菜单顺序和顶部快捷筛选入口",
        icon = MonicaIcons.Action.list,
        onClick = onOpenPasswordList,
    )
    CustomizationNavigationCard(
        title = "密码卡片调整",
        subtitle = "重做密码卡片的内容、堆叠和分组体验",
        icon = MonicaIcons.Navigation.passwords,
        onClick = onOpenPasswordCard,
    )
    CustomizationNavigationCard(
        title = "验证器卡片调整",
        subtitle = "自定义验证码、进度条和卡片字段顺序",
        icon = MonicaIcons.Navigation.authenticator,
        onClick = onOpenAuthenticatorCard,
    )
    CustomizationNavigationCard(
        title = "添加密码页面字段定制",
        subtitle = "选择编辑器字段卡片并管理预设自定义字段",
        icon = MonicaIcons.Field.account,
        onClick = onOpenPasswordFields,
    )
    CustomizationNavigationCard(
        title = "图标设置",
        subtitle = "按页面控制密码、验证器和 Passkey 卡片图标",
        icon = MonicaIcons.Action.image,
        onClick = onOpenIcons,
    )
}

@Composable
internal fun PasswordListCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var contentOrder by remember(preferences.passwordPageVisibleContentTypes) {
        mutableStateOf(orderedWithMissing(preferences.passwordPageVisibleContentTypes, passwordContentTypes))
    }

    Text(
        text = "自定义密码列表顶部入口和聚合内容；密码项目始终保留为第一个内容类型。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = "密码页面聚合",
        subtitle = "启用后，卡包、笔记、验证器和 Passkey 可在密码页统一显示。添加按钮会同步切换为对应菜单。",
    ) {
        PreferenceSwitchRow(
            title = "聚合显示其他内容",
            subtitle = if (preferences.passwordPageAggregateEnabled) {
                "已启用；添加按钮使用可展开菜单"
            } else {
                "已关闭；添加按钮直接创建密码"
            },
            icon = MonicaIcons.Navigation.dashboard,
            checked = preferences.passwordPageAggregateEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    derivePasswordPagePreferences(
                        base = preferences,
                        order = contentOrder,
                        enabledTypes = preferences.passwordPageVisibleContentTypes.toSet(),
                        aggregateEnabled = enabled,
                    ),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "聚合内容与添加菜单顺序",
        subtitle = "隐藏的类型不会出现在密码页或添加菜单。上下调整会同步添加菜单；聚合列表仍按类型规则和更新时间排序。",
    ) {
        val enabledTypes = preferences.passwordPageVisibleContentTypes.toSet()
        contentOrder.forEachIndexed { index, type ->
            val locked = type == UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD
            OrderedVisibilityRow(
                title = passwordContentTypeLabel(type),
                subtitle = if (locked) "固定启用并保持首位" else passwordContentTypeDescription(type),
                icon = passwordContentTypeIcon(type),
                visible = locked || type in enabledTypes,
                orderLabel = if (locked || type in enabledTypes) {
                    "菜单顺序 ${enabledFieldsInOrder(contentOrder, enabledTypes).indexOf(type) + 1}"
                } else {
                    "隐藏"
                },
                locked = locked,
                canMoveUp = !locked && index > 1,
                canMoveDown = !locked && index < contentOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledTypes.toMutableSet().apply {
                        if (visible) add(type) else remove(type)
                        add(UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD)
                    }
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = contentOrder,
                            enabledTypes = updatedEnabled,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
                onMoveUp = {
                    val updatedOrder = contentOrder.moved(index, -1, firstMovableIndex = 1)
                    contentOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = updatedOrder,
                            enabledTypes = enabledTypes,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
                onMoveDown = {
                    val updatedOrder = contentOrder.moved(index, 1, firstMovableIndex = 1)
                    contentOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = updatedOrder,
                            enabledTypes = enabledTypes,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
            )
        }
    }

    CustomizationSectionCard(
        title = "快捷筛选",
        subtitle = "控制密码列表顶部的常用筛选和分类入口。",
    ) {
        PreferenceSwitchRow(
            title = "显示快捷筛选",
            subtitle = "收藏、2FA、笔记、未分类和本地项目等真实筛选入口",
            icon = MonicaIcons.Action.search,
            checked = preferences.passwordListQuickFiltersEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordListQuickFiltersEnabled = enabled),
                )
            },
        )
        PreferenceSwitchRow(
            title = "显示分类快捷筛选",
            subtitle = "在密码列表顶部显示已有分类的快捷入口",
            icon = MonicaIcons.Action.folder,
            checked = preferences.passwordListCategoryQuickFiltersEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordListCategoryQuickFiltersEnabled = enabled),
                )
            },
        )
    }

    UnavailableInfoCard(
        title = "快捷文件夹与路径栏",
        detail = "Android 原版依赖其文件夹导航模型。Windows 当前没有等价的可持久化路径层级，因此不提供看似可用的开关。",
        icon = MonicaIcons.Action.folder,
    )
    UnavailableInfoCard(
        title = "系统返回进入父目录",
        detail = "Windows 桌面导航不使用 Android 系统返回手势；此能力在当前平台不可用。",
        icon = MonicaIcons.Navigation.back,
    )
    UnavailableInfoCard(
        title = "快捷入口",
        detail = "Android 的“最近打开/经常打开”依赖访问次数与最近访问时间统计；当前 KMP 数据模型尚未记录这些指标，因此不提供无效开关。",
        icon = MonicaIcons.Navigation.home,
    )
}

@Composable
internal fun PasswordCardCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var previewSelected by remember { mutableStateOf(false) }
    var previewFavorite by remember { mutableStateOf(false) }
    var fieldOrder by remember(preferences.passwordCardDisplayFields) {
        mutableStateOf(orderedWithMissing(preferences.passwordCardDisplayFields, passwordCardFields))
    }
    val previewEntry = remember {
        VaultEntry(
            id = "settings-password-preview",
            title = "GitHub - Monica-all",
            username = "joyins",
            password = "preview-only",
            website = "https://github.com",
            hasAuthenticator = true,
        )
    }

    CustomizationSectionCard(
        title = "密码卡片预览",
        subtitle = "使用与密码列表相同的真实 PasswordEntryCard；点击卡片或收藏按钮可检查交互状态。",
        containerEmphasis = true,
    ) {
        PasswordEntryCard(
            entry = previewEntry.copy(isFavorite = previewFavorite),
            selected = previewSelected,
            onClick = { previewSelected = !previewSelected },
            onToggleFavorite = { previewFavorite = !previewFavorite },
            customization = preferences,
            authenticatorCode = "123456",
            stackCount = 3,
        )
    }

    CustomizationSectionCard(
        title = "内联验证器",
        subtitle = "密码绑定验证器后，可直接在密码卡片显示当前验证码。",
    ) {
        PreferenceSwitchRow(
            title = "显示验证器验证码",
            subtitle = "仅对已绑定验证器的密码卡片生效",
            icon = MonicaIcons.Navigation.authenticator,
            checked = preferences.passwordCardShowAuthenticator,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordCardShowAuthenticator = enabled),
                )
            },
        )
        PreferenceSwitchRow(
            title = "显示验证码时隐藏其他内容",
            subtitle = "保留标题和验证码，隐藏用户名与网站字段",
            icon = MonicaIcons.Action.visibilityOff,
            checked = preferences.passwordCardHideOtherContentWhenAuthenticator,
            enabled = preferences.passwordCardShowAuthenticator,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordCardHideOtherContentWhenAuthenticator = enabled),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "堆叠卡片模式",
        subtitle = "控制同一分组中的密码是按需展开还是始终完整显示。",
    ) {
        ChoiceOptionCard(
            title = "自动",
            subtitle = "多个项目时显示堆叠数量，并按当前页面状态展开",
            icon = MonicaIcons.Navigation.dashboard,
            selected = preferences.stackCardMode == UiCustomizationPreferences.STACK_CARD_AUTO,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(stackCardMode = UiCustomizationPreferences.STACK_CARD_AUTO),
                )
            },
        )
        ChoiceOptionCard(
            title = "始终展开",
            subtitle = "分组中的每个密码始终显示为独立卡片",
            icon = MonicaIcons.Action.expandMore,
            selected = preferences.stackCardMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(stackCardMode = UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "分组方式",
        subtitle = "选择密码卡片生成堆叠分组键的规则。",
    ) {
        passwordGroupOptions.forEach { option ->
            ChoiceOptionCard(
                title = option.title,
                subtitle = option.subtitle,
                icon = option.icon,
                selected = preferences.passwordGroupMode == option.value,
                onClick = {
                    state.updateUiCustomizationPreferences(
                        preferences.copy(passwordGroupMode = option.value),
                    )
                },
            )
        }
    }

    CustomizationSectionCard(
        title = "网站匹配规则",
        subtitle = "严格模式按完整网站匹配；宽松模式允许同一主域名的地址进入同一堆叠。",
    ) {
        ChoiceOptionCard(
            title = "严格匹配",
            subtitle = "不同子域名或路径保持分离",
            icon = MonicaIcons.Field.security,
            selected = preferences.passwordWebsiteStackMatchMode == UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordWebsiteStackMatchMode = UiCustomizationPreferences.WEBSITE_MATCH_STRICT),
                )
            },
        )
        ChoiceOptionCard(
            title = "宽松匹配",
            subtitle = "按主域名归并相关网站",
            icon = MonicaIcons.Field.website,
            selected = preferences.passwordWebsiteStackMatchMode == UiCustomizationPreferences.WEBSITE_MATCH_RELAXED,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordWebsiteStackMatchMode = UiCustomizationPreferences.WEBSITE_MATCH_RELAXED),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "卡片显示字段",
        subtitle = "用户名和网站可以独立隐藏，并按上下按钮调整显示顺序。",
    ) {
        val enabledFields = preferences.passwordCardDisplayFields.toSet()
        fieldOrder.forEachIndexed { index, field ->
            OrderedVisibilityRow(
                title = passwordCardFieldLabel(field),
                subtitle = passwordCardFieldDescription(field),
                icon = passwordCardFieldIcon(field),
                visible = field in enabledFields,
                orderLabel = if (field in enabledFields) "顺序 ${enabledFieldsInOrder(fieldOrder, enabledFields).indexOf(field) + 1}" else "隐藏",
                canMoveUp = index > 0,
                canMoveDown = index < fieldOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledFields.toMutableSet().apply {
                        if (visible) add(field) else remove(field)
                    }
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(fieldOrder.filter(updatedEnabled::contains)),
                    )
                },
                onMoveUp = {
                    val updatedOrder = fieldOrder.moved(index, -1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(updatedOrder.filter(enabledFields::contains)),
                    )
                },
                onMoveDown = {
                    val updatedOrder = fieldOrder.moved(index, 1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(updatedOrder.filter(enabledFields::contains)),
                    )
                },
            )
        }
    }
}

@Composable
internal fun AuthenticatorCardCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var fieldOrder by remember(preferences.authenticatorCardDisplayFields) {
        mutableStateOf(orderedWithMissing(preferences.authenticatorCardDisplayFields, authenticatorCardFields))
    }

    CustomizationSectionCard(
        title = "验证器卡片预览",
        subtitle = "预览会即时反映验证码隐藏、字段、图标和进度条设置。",
        containerEmphasis = true,
    ) {
        AuthenticatorSettingsPreview(preferences)
    }

    CustomizationSectionCard(
        title = "验证器设置",
        subtitle = "这些设置直接用于 Windows 验证器列表。",
    ) {
        PreferenceSwitchRow(
            title = "默认隐藏验证码",
            subtitle = "进入页面时先显示遮罩，用户主动操作后再查看验证码",
            icon = MonicaIcons.Action.visibilityOff,
            checked = preferences.authenticatorCardHideCodeByDefault,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(authenticatorCardHideCodeByDefault = enabled),
                )
            },
        )
        PreferenceSwitchRow(
            title = "统一进度条",
            subtitle = "为 TOTP 卡片显示统一的到期进度指示",
            icon = MonicaIcons.Action.history,
            checked = preferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(
                        validatorUnifiedProgressBar = if (enabled) {
                            UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED
                        } else {
                            UiCustomizationPreferences.UNIFIED_PROGRESS_DISABLED
                        },
                    ),
                )
            },
        )
        PreferenceSwitchRow(
            title = "平滑进度",
            subtitle = "统一进度条和卡片独立进度都会连续更新；关闭后按整秒更新",
            icon = MonicaIcons.Action.refresh,
            checked = preferences.validatorSmoothProgress,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorSmoothProgress = enabled),
                )
            },
        )
        PreferenceSwitchRow(
            title = "临近过期时复制下一组验证码",
            subtitle = "当前周期剩余 5 秒内复制 TOTP 时，直接写入下一周期验证码",
            icon = MonicaIcons.Action.copy,
            checked = preferences.copyNextCodeWhenExpiring,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(copyNextCodeWhenExpiring = enabled),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "进度条样式",
        subtitle = "样式会应用到验证器卡片的到期进度。",
    ) {
        ChoiceOptionCard(
            title = "线性",
            subtitle = "使用连续水平进度条",
            icon = MonicaIcons.Action.list,
            selected = preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_LINEAR,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorProgressBarStyle = UiCustomizationPreferences.PROGRESS_STYLE_LINEAR),
                )
            },
        )
        ChoiceOptionCard(
            title = "波浪",
            subtitle = "使用连续波形曲线表现剩余时间",
            icon = MonicaIcons.Action.more,
            selected = preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_WAVE,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorProgressBarStyle = UiCustomizationPreferences.PROGRESS_STYLE_WAVE),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = "卡片显示字段",
        subtitle = "发行者和账户名可以独立隐藏，并调整显示顺序。",
    ) {
        val enabledFields = preferences.authenticatorCardDisplayFields.toSet()
        fieldOrder.forEachIndexed { index, field ->
            OrderedVisibilityRow(
                title = authenticatorCardFieldLabel(field),
                subtitle = authenticatorCardFieldDescription(field),
                icon = authenticatorCardFieldIcon(field),
                visible = field in enabledFields,
                orderLabel = if (field in enabledFields) "顺序 ${enabledFieldsInOrder(fieldOrder, enabledFields).indexOf(field) + 1}" else "隐藏",
                canMoveUp = index > 0,
                canMoveDown = index < fieldOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledFields.toMutableSet().apply {
                        if (visible) add(field) else remove(field)
                    }
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = fieldOrder.filter(updatedEnabled::contains),
                        ),
                    )
                },
                onMoveUp = {
                    val updatedOrder = fieldOrder.moved(index, -1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = updatedOrder.filter(enabledFields::contains),
                        ),
                    )
                },
                onMoveDown = {
                    val updatedOrder = fieldOrder.moved(index, 1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = updatedOrder.filter(enabledFields::contains),
                        ),
                    )
                },
            )
        }
    }

    UnavailableInfoCard(
        title = "验证器震动",
        detail = "Android 原版可在验证码刷新时触发设备震动。Windows 桌面没有对应的触觉反馈通道，此项明确不可用。",
        icon = MonicaIcons.Navigation.authenticator,
    )
}

@Composable
internal fun PasswordFieldCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    val defaults = remember { UiCustomizationPreferences() }
    var showPresetEditor by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<PresetCustomFieldPreference?>(null) }
    var deletePreset by remember { mutableStateOf<PresetCustomFieldPreference?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var showClearConfirmation by remember { mutableStateOf(false) }

    Text(
        text = "选择添加或编辑密码时显示的字段卡片。关闭卡片不会删除已保存的数据。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = "字段卡片",
        subtitle = "包含用户名与账户分离，以及六组可配置字段卡片。",
    ) {
        PreferenceSwitchRow(
            title = "区分用户名与账户",
            subtitle = "将登录用户名和账户标识作为独立输入处理",
            icon = MonicaIcons.Field.account,
            checked = preferences.separateUsernameAccountEnabled,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(separateUsernameAccountEnabled = it)) },
        )
        PreferenceSwitchRow(
            title = "密码安全验证",
            subtitle = "显示可绑定到密码条目的 TOTP 验证器密钥",
            icon = MonicaIcons.Field.security,
            checked = preferences.passwordFieldSecurityVerification,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldSecurityVerification = it)) },
        )
        PreferenceSwitchRow(
            title = "分类与备注",
            subtitle = "显示分类选择、标签和备注字段",
            icon = MonicaIcons.Field.notes,
            checked = preferences.passwordFieldCategoryAndNotes,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldCategoryAndNotes = it)) },
        )
        PreferenceSwitchRow(
            title = "应用绑定",
            subtitle = "显示关联应用、包名和自动填充绑定",
            icon = MonicaIcons.Action.link,
            checked = preferences.passwordFieldAppBinding,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldAppBinding = it)) },
        )
        PreferenceSwitchRow(
            title = "个人信息",
            subtitle = "显示邮箱和电话号码字段",
            icon = MonicaIcons.Field.account,
            checked = preferences.passwordFieldPersonalInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldPersonalInfo = it)) },
        )
        PreferenceSwitchRow(
            title = "地址信息",
            subtitle = "显示街道、城市、地区、邮编和国家字段",
            icon = MonicaIcons.Navigation.home,
            checked = preferences.passwordFieldAddressInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldAddressInfo = it)) },
        )
        PreferenceSwitchRow(
            title = "支付信息",
            subtitle = "显示卡号、持卡人、有效期和安全码字段",
            icon = MonicaIcons.Navigation.wallet,
            checked = preferences.passwordFieldPaymentInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldPaymentInfo = it)) },
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = { showResetConfirmation = true },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("重置字段卡片")
        }
        OutlinedButton(
            onClick = { showClearConfirmation = true },
            enabled = preferences.presetCustomFields.isNotEmpty(),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("清空预设")
        }
    }

    CustomizationSectionCard(
        title = "预设自定义字段",
        subtitle = "预设会出现在密码编辑器中；字段名不能为空。敏感字段按密码方式展示。",
    ) {
        if (preferences.presetCustomFields.isEmpty()) {
            Text(
                text = "暂无预设字段",
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            preferences.presetCustomFields.forEach { preset ->
                PresetFieldCard(
                    preset = preset,
                    onEdit = {
                        editingPreset = preset
                        showPresetEditor = true
                    },
                    onDelete = { deletePreset = preset },
                )
            }
        }
        Button(
            onClick = {
                editingPreset = null
                showPresetEditor = true
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加预设字段")
        }
    }

    if (showPresetEditor) {
        PresetFieldEditorDialog(
            preset = editingPreset,
            onDismiss = { showPresetEditor = false },
            onSave = { draft ->
                val saved = draft.copy(
                    id = editingPreset?.id ?: nextPresetId(preferences.presetCustomFields),
                ).normalized()
                val updated = if (editingPreset == null) {
                    preferences.presetCustomFields + saved
                } else {
                    preferences.presetCustomFields.map { current ->
                        if (current.id == editingPreset?.id) saved else current
                    }
                }
                state.updateUiCustomizationPreferences(preferences.copy(presetCustomFields = updated))
                showPresetEditor = false
            },
        )
    }

    deletePreset?.let { preset ->
        ConfirmationDialog(
            title = "删除预设字段",
            detail = "确定删除“${preset.fieldName}”吗？已有密码中的自定义字段数据不会被删除。",
            confirmLabel = "删除",
            destructive = true,
            onDismiss = { deletePreset = null },
            onConfirm = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(presetCustomFields = preferences.presetCustomFields.filterNot { it.id == preset.id }),
                )
                deletePreset = null
            },
        )
    }

    if (showResetConfirmation) {
        ConfirmationDialog(
            title = "重置字段卡片",
            detail = "恢复六组标准字段卡片的默认显示状态；“区分用户名与账户”和预设自定义字段会保留。",
            confirmLabel = "重置",
            onDismiss = { showResetConfirmation = false },
            onConfirm = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(
                        passwordFieldSecurityVerification = defaults.passwordFieldSecurityVerification,
                        passwordFieldCategoryAndNotes = defaults.passwordFieldCategoryAndNotes,
                        passwordFieldAppBinding = defaults.passwordFieldAppBinding,
                        passwordFieldPersonalInfo = defaults.passwordFieldPersonalInfo,
                        passwordFieldAddressInfo = defaults.passwordFieldAddressInfo,
                        passwordFieldPaymentInfo = defaults.passwordFieldPaymentInfo,
                    ),
                )
                showResetConfirmation = false
            },
        )
    }

    if (showClearConfirmation) {
        ConfirmationDialog(
            title = "清空全部预设",
            detail = "这会移除密码编辑器中的全部预设模板，但不会删除已有密码保存的数据。",
            confirmLabel = "清空",
            destructive = true,
            onDismiss = { showClearConfirmation = false },
            onConfirm = {
                state.updateUiCustomizationPreferences(preferences.copy(presetCustomFields = emptyList()))
                showClearConfirmation = false
            },
        )
    }
}

@Composable
internal fun IconSettingsContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences

    Text(
        text = "统一控制密码、验证器和 Passkey 卡片的图标占位与首字母回退。页面开关只在总开关启用时生效。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = "总开关",
        subtitle = "关闭后所有支持的卡片都不显示图标，页面级选择会保留。",
    ) {
        PreferenceSwitchRow(
            title = "在卡片中显示图标",
            subtitle = "密码、验证器和 Passkey 页的统一图标开关",
            icon = MonicaIcons.Action.image,
            checked = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(iconCardsEnabled = enabled))
            },
        )
    }

    CustomizationSectionCard(
        title = "按页面显示",
        subtitle = "分别控制各页面卡片图标；关闭总开关时暂不生效。",
    ) {
        PreferenceSwitchRow(
            title = "密码页面",
            subtitle = "密码卡片的类型矢量图标或标题首字母",
            icon = MonicaIcons.Navigation.passwords,
            checked = preferences.passwordPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(passwordPageIconEnabled = enabled))
            },
        )
        PreferenceSwitchRow(
            title = "验证器页面",
            subtitle = "验证器卡片的类型矢量图标或发行者首字母",
            icon = MonicaIcons.Navigation.authenticator,
            checked = preferences.authenticatorPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(authenticatorPageIconEnabled = enabled))
            },
        )
        PreferenceSwitchRow(
            title = "Passkey 页面",
            subtitle = "Passkey 卡片的依赖方占位图标或首字母",
            icon = MonicaIcons.Navigation.passkey,
            checked = preferences.passkeyPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(passkeyPageIconEnabled = enabled))
            },
        )
    }

    CustomizationSectionCard(
        title = "未匹配图标处理",
        subtitle = "当项目没有网站图标、上传图标或内置品牌图标时使用。",
    ) {
        unmatchedIconOptions.forEach { option ->
            ChoiceOptionCard(
                title = option.title,
                subtitle = option.subtitle,
                icon = option.icon,
                selected = preferences.unmatchedIconHandlingStrategy == option.value,
                enabled = preferences.iconCardsEnabled,
                onClick = {
                    state.updateUiCustomizationPreferences(
                        preferences.copy(unmatchedIconHandlingStrategy = option.value),
                    )
                },
            )
        }
    }

    UnavailableInfoCard(
        title = "当前图标来源限制",
        detail = "Windows 当前只渲染内置类型矢量图标和首字母；Android 上传图片、favicon 与 Passkey 远程图标尚未接入跨平台图像解码，因此不会把通用占位图声称为真实品牌图标。",
        icon = MonicaIcons.Field.source,
        unavailableLabel = "真实图片尚未接入",
    )
}

@Composable
internal fun ExtensionsSettingsContent(
    state: VaultAppState,
    onClipboardClick: () -> Unit,
    onOpenPasswordCard: () -> Unit,
    onOpenAuthenticatorCard: () -> Unit,
) {
    val preferences = state.uiCustomizationPreferences

    Text(
        text = "扩展功能沿用 Android 原版分区；Windows 只展示已接入的真实行为。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(title = "快速初始化") {
        UnavailableCapabilityRow(
            title = "重新运行快速初始化",
            detail = "KMP 当前没有可安全回滚的初始化向导；页面定制、导航和安全设置可在对应页面逐项修改。",
            icon = MonicaIcons.Navigation.settings,
        )
    }

    CustomizationSectionCard(title = "安全设置") {
        SettingsActionRow(
            title = "剪贴板自动清除",
            subtitle = clipboardClearSummary(state.clipboardClearSeconds),
            icon = MonicaIcons.Action.copy,
            actionLabel = "设置",
            onClick = onClipboardClick,
        )
    }

    CustomizationSectionCard(title = "显示选项") {
        ChoiceOptionCard(
            title = "显示全部",
            subtitle = "标题、用户名和网站",
            icon = MonicaIcons.Action.list,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL),
                )
            },
        )
        ChoiceOptionCard(
            title = "标题和用户名",
            subtitle = "隐藏网站字段",
            icon = MonicaIcons.Field.account,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME),
                )
            },
        )
        ChoiceOptionCard(
            title = "仅标题",
            subtitle = "隐藏用户名和网站字段",
            icon = MonicaIcons.Navigation.passwords,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY),
                )
            },
        )
        SettingsActionRow(
            title = "完整卡片调整",
            subtitle = "当前：${passwordCardModeLabel(preferences.passwordCardDisplayMode)} · 设置字段顺序、验证器和堆叠规则",
            icon = MonicaIcons.Navigation.passwords,
            actionLabel = "调整",
            onClick = onOpenPasswordCard,
        )
        PreferenceSwitchRow(
            title = "智能去重",
            subtitle = "仅在无搜索的全部来源视图合并等价副本；依次优先信息完整、已收藏、Conflict/非本地来源及更新时间较新的项目",
            icon = MonicaIcons.Navigation.dashboard,
            checked = preferences.smartDeduplicationEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(smartDeduplicationEnabled = enabled),
                )
            },
        )
        PreferenceSwitchRow(
            title = "密码详情安全分析",
            subtitle = "在密码详情中显示弱密码、重复使用和不安全网站检查",
            icon = MonicaIcons.Field.security,
            checked = preferences.passwordDetailSecurityAnalysisEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordDetailSecurityAnalysisEnabled = enabled),
                )
            },
        )
        UnavailableCapabilityRow(
            title = "滑动选择模式",
            detail = "依赖 Android 触屏滑动手势；Windows 使用鼠标、键盘和显式选择控件。",
            icon = MonicaIcons.Action.list,
        )
    }

    CustomizationSectionCard(title = "Steam 设置") {
        UnavailableCapabilityRow(
            title = "Steam 迷你资料背景",
            detail = "Android 原版依赖移动端 Steam 资料展示和网络会话；Windows 后端尚未接入，不能伪装为已生效。",
            icon = MonicaIcons.Navigation.steam,
        )
    }

    CustomizationSectionCard(title = "验证器设置") {
        SettingsActionRow(
            title = "验证器卡片显示",
            subtitle = "验证码、字段和进度条设置",
            icon = MonicaIcons.Navigation.authenticator,
            actionLabel = "调整",
            onClick = onOpenAuthenticatorCard,
        )
        PreferenceSwitchRow(
            title = "临近过期时复制下一组验证码",
            subtitle = "当前周期剩余 5 秒内复制 TOTP 时，直接写入下一周期验证码",
            icon = MonicaIcons.Action.copy,
            checked = preferences.copyNextCodeWhenExpiring,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(copyNextCodeWhenExpiring = enabled),
                )
            },
        )
        UnavailableCapabilityRow(
            title = "验证器震动",
            detail = "Windows 桌面没有 Android 设备震动通道，当前不可用。",
            icon = MonicaIcons.Navigation.authenticator,
        )
    }

    UnavailableInfoCard(
        title = "Windows 平台能力",
        detail = buildString {
            append("本页真实可用：加密持久化设置、剪贴板定时清除、密码显示策略和验证器复制策略。")
            append(" 浏览器桥接")
            append(if (state.browserBridgeCapability.available) "已连接。" else "当前未连接。")
            append(" 移动端手势、震动与 Steam 背景保持明确不可用。")
        },
        icon = MonicaIcons.Navigation.settings,
        unavailableLabel = "平台说明",
    )
}

@Composable
private fun CustomizationNavigationCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp).semantics(mergeDescendants = true) {
            contentDescription = "$title，$subtitle"
        },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp, pressedElevation = 3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CustomizationSectionCard(
    title: String,
    subtitle: String? = null,
    containerEmphasis: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (containerEmphasis) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (containerEmphasis) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (containerEmphasis) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.42f else 0.22f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                    contentDescription = title
                },
            )
        }
    }
}

@Composable
private fun OrderedVisibilityRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    visible: Boolean,
    orderLabel: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    locked: Boolean = false,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (visible) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.58f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(orderLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(MonicaIcons.Action.expandLess, contentDescription = "$title 上移")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(MonicaIcons.Action.expandMore, contentDescription = "$title 下移")
            }
            Switch(
                checked = visible,
                onCheckedChange = onVisibleChange,
                enabled = !locked,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                    contentDescription = if (locked) "$title 固定启用" else "$title 显示开关"
                },
            )
        }
    }
}

@Composable
private fun ChoiceOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) {
            contentDescription = "$title，$subtitle，${if (selected) "已选择" else "未选择"}"
        },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            },
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) {
            contentDescription = "$title，$subtitle，$actionLabel"
        },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnavailableInfoCard(
    title: String,
    detail: String,
    icon: ImageVector,
    unavailableLabel: String = "Windows 不可用",
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(unavailableLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun UnavailableCapabilityRow(
    title: String,
    detail: String,
    icon: ImageVector,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Windows 不可用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun AuthenticatorSettingsPreview(preferences: UiCustomizationPreferences) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (preferences.iconCardsEnabled &&
                    preferences.authenticatorPageIconEnabled &&
                    preferences.unmatchedIconHandlingStrategy != UiCustomizationPreferences.UNMATCHED_HIDE
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (preferences.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL) {
                                Text("G", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(MonicaIcons.Navigation.authenticator, contentDescription = "GitHub 验证器图标")
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("GitHub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    preferences.authenticatorCardDisplayFields.forEach { field ->
                        Text(
                            text = when (field) {
                                UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> "发行者：GitHub"
                                UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> "账户：joyins@example.com"
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = if (preferences.authenticatorCardHideCodeByDefault) "••• •••" else "123 456",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (preferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED) {
                val progress = if (preferences.validatorSmoothProgress) 0.63f else 0.67f
                if (preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_WAVE) {
                    WaveProgressPreview(progress)
                } else {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaveProgressPreview(progress: Float) {
    val activeSegments = (progress * 12).toInt().coerceIn(0, 12)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(12) { index ->
            Surface(
                modifier = Modifier.weight(1f).height(if (index % 2 == 0) 6.dp else 10.dp),
                shape = CircleShape,
                color = if (index < activeSegments) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            ) {}
        }
    }
}

@Composable
private fun PresetFieldCard(
    preset: PresetCustomFieldPreference,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MonicaIcons.Field.key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(preset.fieldName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        buildList {
                            add(presetFieldTypeLabel(preset.fieldType))
                            if (preset.isSensitive) add("敏感")
                            if (preset.isRequired) add("必填")
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (preset.defaultValue.isNotBlank() || preset.placeholder.isNotBlank()) {
                        Text(
                            listOfNotNull(
                                preset.defaultValue.takeIf(String::isNotBlank)?.let { "默认值：$it" },
                                preset.placeholder.takeIf(String::isNotBlank)?.let { "提示：$it" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(MonicaIcons.Action.edit, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("编辑")
                }
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun PresetFieldEditorDialog(
    preset: PresetCustomFieldPreference?,
    onDismiss: () -> Unit,
    onSave: (PresetCustomFieldPreference) -> Unit,
) {
    var fieldName by remember(preset?.id) { mutableStateOf(preset?.fieldName.orEmpty()) }
    var fieldType by remember(preset?.id) { mutableStateOf(preset?.fieldType ?: PresetCustomFieldPreference.TYPE_TEXT) }
    var sensitive by remember(preset?.id) { mutableStateOf(preset?.isSensitive ?: false) }
    var required by remember(preset?.id) { mutableStateOf(preset?.isRequired ?: false) }
    var defaultValue by remember(preset?.id) { mutableStateOf(preset?.defaultValue.orEmpty()) }
    var placeholder by remember(preset?.id) { mutableStateOf(preset?.placeholder.orEmpty()) }
    var typeMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (preset == null) "添加预设字段" else "编辑预设字段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fieldName,
                    onValueChange = { fieldName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("字段名（必填）") },
                    singleLine = true,
                    supportingText = if (fieldName.isBlank()) ({ Text("请输入可识别的字段名称") }) else null,
                )
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { typeMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("字段类型：${presetFieldTypeLabel(fieldType)}", modifier = Modifier.weight(1f))
                        Icon(MonicaIcons.Action.expandMore, contentDescription = "展开字段类型")
                    }
                    DropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        PresetCustomFieldPreference.FIELD_TYPES.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(presetFieldTypeLabel(type)) },
                                trailingIcon = if (fieldType == type) {
                                    { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                                } else null,
                                onClick = {
                                    fieldType = type
                                    if (type == PresetCustomFieldPreference.TYPE_PASSWORD) sensitive = true
                                    typeMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                DialogSwitchRow("敏感字段", "以密码方式遮罩显示", sensitive) { sensitive = it }
                DialogSwitchRow("必填字段", "创建密码时要求填写", required) { required = it }
                OutlinedTextField(
                    value = defaultValue,
                    onValueChange = { defaultValue = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("默认值") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = placeholder,
                    onValueChange = { placeholder = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("输入提示") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        PresetCustomFieldPreference(
                            id = preset?.id.orEmpty(),
                            fieldName = fieldName,
                            fieldType = fieldType,
                            isSensitive = sensitive,
                            isRequired = required,
                            defaultValue = defaultValue,
                            placeholder = placeholder,
                        ),
                    )
                },
                enabled = fieldName.isNotBlank(),
            ) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun DialogSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun ConfirmationDialog(
    title: String,
    detail: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun derivePasswordPagePreferences(
    base: UiCustomizationPreferences,
    order: List<String>,
    enabledTypes: Set<String>,
    aggregateEnabled: Boolean,
): UiCustomizationPreferences {
    val normalizedOrder = orderedWithMissing(order, passwordContentTypes)
    val normalizedEnabled = normalizedOrder.filter { type ->
        type == UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD || type in enabledTypes
    }
    val addOrder = normalizedOrder.mapNotNull(::contentTypeToAddAction).distinct()
    val enabledActions = normalizedEnabled.mapNotNull(::contentTypeToAddAction).distinct()
    return base.copy(
        passwordPageAggregateEnabled = aggregateEnabled,
        passwordPageVisibleContentTypes = normalizedEnabled,
        addButtonBehaviorMode = if (aggregateEnabled) {
            UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU
        } else {
            UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD
        },
        addButtonMenuOrder = addOrder,
        addButtonMenuEnabledActions = enabledActions,
    )
}

private fun contentTypeToAddAction(type: String): String? = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> UiCustomizationPreferences.ADD_ACTION_PASSWORD
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> UiCustomizationPreferences.ADD_ACTION_BANK_CARD
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.ADD_ACTION_NOTE
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR
    else -> null
}

private fun passwordContentTypeLabel(type: String): String = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> "密码"
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> "卡包"
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> "笔记"
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> "验证器"
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> "Passkey"
    else -> type
}

private fun passwordContentTypeDescription(type: String): String = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> "银行卡和证件等钱包项目"
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> "安全笔记项目"
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> "TOTP、HOTP 和 Steam Guard"
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> "保存的 Passkey 元数据"
    else -> "密码项目"
}

private fun passwordContentTypeIcon(type: String): ImageVector = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> MonicaIcons.Navigation.passwords
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> MonicaIcons.Navigation.wallet
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> MonicaIcons.Navigation.notes
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> MonicaIcons.Navigation.passkey
    else -> MonicaIcons.Navigation.settings
}

private fun passwordCardFieldLabel(field: String): String = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> "用户名"
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> "网站"
    else -> field
}

private fun passwordCardFieldDescription(field: String): String = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> "登录用户名或账户标识"
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> "首个关联网站地址"
    else -> "卡片字段"
}

private fun passwordCardFieldIcon(field: String): ImageVector = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> MonicaIcons.Field.account
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> MonicaIcons.Field.website
    else -> MonicaIcons.Field.key
}

private fun authenticatorCardFieldLabel(field: String): String = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> "发行者"
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> "账户名"
    else -> field
}

private fun authenticatorCardFieldDescription(field: String): String = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> "验证码服务或网站名称"
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> "验证码绑定的账户"
    else -> "验证器字段"
}

private fun authenticatorCardFieldIcon(field: String): ImageVector = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> MonicaIcons.Field.security
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> MonicaIcons.Field.account
    else -> MonicaIcons.Field.key
}

private fun passwordCardModeLabel(mode: String): String = when (mode) {
    UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY -> "仅标题"
    UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME -> "标题和用户名"
    else -> "显示全部"
}

private fun clipboardClearSummary(seconds: Int): String = when (seconds) {
    0 -> "从不自动清除"
    in 1..59 -> "$seconds 秒后清除"
    else -> if (seconds % 60 == 0) "${seconds / 60} 分钟后清除" else "$seconds 秒后清除"
}

private fun presetFieldTypeLabel(type: String): String = when (type) {
    PresetCustomFieldPreference.TYPE_TEXT -> "文本"
    PresetCustomFieldPreference.TYPE_PASSWORD -> "密码"
    PresetCustomFieldPreference.TYPE_NUMBER -> "数字"
    PresetCustomFieldPreference.TYPE_DATE -> "日期"
    PresetCustomFieldPreference.TYPE_URL -> "网址"
    PresetCustomFieldPreference.TYPE_EMAIL -> "邮箱"
    PresetCustomFieldPreference.TYPE_PHONE -> "电话"
    else -> "文本"
}

private fun nextPresetId(existing: List<PresetCustomFieldPreference>): String {
    val ids = existing.map(PresetCustomFieldPreference::id).toSet()
    var index = 1
    while ("preset-$index" in ids) index += 1
    return "preset-$index"
}

private fun orderedWithMissing(configured: List<String>, supported: List<String>): List<String> = buildList {
    configured.filter(supported::contains).distinct().forEach(::add)
    supported.filterNot(::contains).forEach(::add)
}

private fun enabledFieldsInOrder(order: List<String>, enabled: Set<String>): List<String> = order.filter(enabled::contains)

private fun List<String>.moved(index: Int, delta: Int, firstMovableIndex: Int = 0): List<String> {
    val target = (index + delta).coerceIn(firstMovableIndex, lastIndex)
    if (index !in indices || target == index) return this
    return toMutableList().apply {
        val item = removeAt(index)
        add(target, item)
    }
}

private data class ChoiceDefinition(
    val value: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
)

private val passwordGroupOptions = listOf(
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_SMART,
        title = "智能堆叠（备注 > 网站 > 应用 > 标题）",
        subtitle = "按可用信息自动选择最稳定的分组键",
        icon = MonicaIcons.Navigation.dashboard,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_NOTE,
        title = "按备注堆叠",
        subtitle = "使用备注首个非空行",
        icon = MonicaIcons.Field.notes,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE,
        title = "按网站堆叠",
        subtitle = "网站地址优先",
        icon = MonicaIcons.Field.website,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_APP,
        title = "按应用堆叠",
        subtitle = "使用应用名称或包标识",
        icon = MonicaIcons.Navigation.home,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
        title = "按标题堆叠",
        subtitle = "严格按完整标题分组",
        icon = MonicaIcons.Field.account,
    ),
)

private val unmatchedIconOptions = listOf(
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_DEFAULT_ICON,
        title = "显示默认图标",
        subtitle = "使用与项目类型一致的 Monica 默认矢量图标",
        icon = MonicaIcons.Field.key,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_INITIAL,
        title = "显示网站或标题首字母",
        subtitle = "从网站域名或标题提取可识别字符",
        icon = MonicaIcons.Field.account,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_HIDE,
        title = "隐藏图标",
        subtitle = "未匹配到真实图标时不占用卡片空间",
        icon = MonicaIcons.Action.visibilityOff,
    ),
)
