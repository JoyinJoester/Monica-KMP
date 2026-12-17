@file:OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.kmp_security_distribution_counts
import monica_kmp.composeapp.generated.resources.kmp_security_summary_description
import monica_kmp.composeapp.generated.resources.security_accounts_need_attention
import monica_kmp.composeapp.generated.resources.security_analysis
import monica_kmp.composeapp.generated.resources.security_no_accounts_need_attention
import org.jetbrains.compose.resources.stringResource

/** Expressive summary entry card for the Security Center in Settings overview & Quick Actions. */
@Composable
internal fun SettingsSecuritySummary(
    onOpen: () -> Unit,
    enabled: Boolean = true,
    report: PasswordSecurityReport? = null,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val fontScale = LocalDensity.current.fontScale
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motion = materialMotionEnabled()
    val desktopMotion = desktopMotionEnabled()

    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()

    val targetContainer = when {
        !enabled -> colors.surfaceContainerLow
        desktop && hovered -> colors.surfaceContainerHighest
        desktop -> colors.surfaceContainerHigh
        else -> colors.surfaceContainerHigh
    }
    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (desktopMotion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "settings_security_summary_bg",
    )
    val containerColor = if (desktopMotion) animatedContainer else targetContainer

    val baseRadius = if (desktop) 24.dp else 28.dp
    val targetRadius = when {
        pressed && enabled -> 18.dp
        desktop && hovered && enabled -> 22.dp
        else -> baseRadius
    }
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "settings_security_summary_radius",
    )
    val cardShape = RoundedCornerShape(if (motion) animatedRadius else targetRadius)

    val targetIconRotation = if (desktop && hovered && enabled) (if (rtl) -10f else 10f) else 0f
    val animatedIconRotation by animateFloatAsState(
        targetValue = targetIconRotation,
        animationSpec = if (desktopMotion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "settings_security_summary_medallion_rot",
    )
    val iconRotation = if (desktopMotion) animatedIconRotation else targetIconRotation

    val targetActionBg = when {
        !enabled -> colors.surfaceContainerHigh
        desktop && hovered -> colors.primary
        else -> colors.primaryContainer
    }
    val targetActionFg = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
        desktop && hovered -> colors.onPrimary
        else -> colors.onPrimaryContainer
    }
    val animatedActionBg by animateColorAsState(
        targetValue = targetActionBg,
        animationSpec = if (desktopMotion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "settings_security_summary_action_bg",
    )
    val animatedActionFg by animateColorAsState(
        targetValue = targetActionFg,
        animationSpec = if (desktopMotion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "settings_security_summary_action_fg",
    )
    val actionBg = if (desktopMotion) animatedActionBg else targetActionBg
    val actionFg = if (desktopMotion) animatedActionFg else targetActionFg

    val tone = report?.let { rememberSecurityHealthTone(it) }
    val shieldShape = MaterialShapes.Cookie9Sided.toShape()
    val allowSubtitleWrap = desktop || fontScale > 1f
    val outerModifier = if (desktop) {
        Modifier.fillMaxWidth()
    } else {
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
    }

    Surface(
        onClick = onOpen,
        enabled = enabled,
        shape = cardShape,
        color = containerColor,
        interactionSource = interactionSource,
        modifier = outerModifier.hoverable(interactionSource, enabled = enabled),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 88.dp)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            val compactHeader = maxWidth < 330.dp && fontScale >= 1.35f

            val leadingMedallion: @Composable () -> Unit = {
                if (report != null) {
                    SecurityScoreMedallion(
                        report = report,
                        medallionSize = if (fontScale >= 1.35f) 66.dp else 58.dp,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .graphicsLayer { rotationZ = iconRotation }
                            .background(
                                color = if (enabled) colors.primaryContainer else colors.surfaceContainerHighest,
                                shape = shieldShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                            tint = if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant.copy(alpha = 0.38f),
                        )
                    }
                }
            }

            val trailingButton: @Composable () -> Unit = {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = actionBg,
                    contentColor = actionFg,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (desktop) MonicaIcons.Navigation.forward else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(if (desktop) 20.dp else 22.dp),
                        )
                    }
                }
            }

            val copyBlock: @Composable (Modifier) -> Unit = { blockModifier ->
                Column(
                    modifier = blockModifier,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.security_analysis),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (tone != null) {
                            Surface(
                                shape = CircleShape,
                                color = tone.containerColor,
                                contentColor = tone.contentColor,
                            ) {
                                Text(
                                    text = stringResource(tone.statusRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    val subtitle = when {
                        report == null || report.totalPasswords == 0 ->
                            stringResource(Res.string.kmp_security_summary_description)
                        report.findings.isEmpty() ->
                            stringResource(Res.string.security_no_accounts_need_attention)
                        else ->
                            stringResource(Res.string.security_accounts_need_attention, report.findings.size)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.38f),
                        maxLines = if (allowSubtitleWrap) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (compactHeader) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            leadingMedallion()
                            trailingButton()
                        }
                        copyBlock(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        leadingMedallion()
                        copyBlock(Modifier.weight(1f))
                        trailingButton()
                    }
                }

                if (report != null && report.totalPasswords > 0) {
                    val activeIssues = PasswordSecurityIssue.entries.mapNotNull { issue ->
                        val count = securityIssueCount(report, issue)
                        if (count > 0) issue to count else null
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecuritySegmentedHealthBar(
                            totalPasswords = report.totalPasswords,
                            atRiskCount = report.findings.size,
                            height = 6.dp,
                        )
                        if (activeIssues.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                activeIssues.forEach { (issue, count) ->
                                    val (pillBg, pillFg) = securityIssueToneColors(
                                        issue = issue,
                                        flagged = true,
                                        selected = false,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = pillBg,
                                        contentColor = pillFg,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = securityIssueIcon(issue),
                                                contentDescription = null,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = securityIssueTitle(issue),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = count.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(
                                    Res.string.kmp_security_distribution_counts,
                                    0,
                                    report.totalPasswords,
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
