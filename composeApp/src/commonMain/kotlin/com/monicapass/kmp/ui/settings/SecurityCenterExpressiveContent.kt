@file:OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.monicapass.kmp.domain.PasswordSecurityFinding
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.components.MorphPolygonShape
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.providers.NativeSearchField
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.desktop_analysis_all
import monica_kmp.composeapp.generated.resources.desktop_analysis_live
import monica_kmp.composeapp.generated.resources.duplicate_passwords
import monica_kmp.composeapp.generated.resources.global_fill_unnamed
import monica_kmp.composeapp.generated.resources.kmp_security_category_empty
import monica_kmp.composeapp.generated.resources.kmp_security_distribution
import monica_kmp.composeapp.generated.resources.kmp_security_distribution_counts
import monica_kmp.composeapp.generated.resources.kmp_security_http
import monica_kmp.composeapp.generated.resources.kmp_security_http_description
import monica_kmp.composeapp.generated.resources.kmp_security_no_passwords
import monica_kmp.composeapp.generated.resources.kmp_security_reused_description
import monica_kmp.composeapp.generated.resources.kmp_security_scope
import monica_kmp.composeapp.generated.resources.kmp_security_scope_description
import monica_kmp.composeapp.generated.resources.kmp_security_stale
import monica_kmp.composeapp.generated.resources.kmp_security_stale_description
import monica_kmp.composeapp.generated.resources.kmp_security_weak
import monica_kmp.composeapp.generated.resources.kmp_security_weak_description
import monica_kmp.composeapp.generated.resources.no_results
import monica_kmp.composeapp.generated.resources.search
import monica_kmp.composeapp.generated.resources.security_accounts_need_attention
import monica_kmp.composeapp.generated.resources.security_analysis_realtime
import monica_kmp.composeapp.generated.resources.security_analysis_scope_title
import monica_kmp.composeapp.generated.resources.security_issue_duplicate_password_subtitle
import monica_kmp.composeapp.generated.resources.security_issue_simple_count_subtitle
import monica_kmp.composeapp.generated.resources.security_no_accounts_need_attention
import monica_kmp.composeapp.generated.resources.security_reuse_group
import monica_kmp.composeapp.generated.resources.security_risk_cards_title
import monica_kmp.composeapp.generated.resources.security_score_fair
import monica_kmp.composeapp.generated.resources.security_score_good
import monica_kmp.composeapp.generated.resources.security_score_needs_attention
import monica_kmp.composeapp.generated.resources.security_score_out_of_100
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Immutable
internal data class SecurityHealthTone(
    val containerColor: Color,
    val contentColor: Color,
    val ringColor: Color,
    val polygon: RoundedPolygon,
    val statusRes: StringResource,
)

@Composable
internal fun rememberSecurityHealthTone(report: PasswordSecurityReport): SecurityHealthTone {
    val colors = MaterialTheme.colorScheme
    return when {
        report.totalPasswords == 0 -> SecurityHealthTone(
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant,
            ringColor = colors.outlineVariant,
            polygon = MaterialShapes.Clover4Leaf,
            statusRes = Res.string.kmp_security_no_passwords,
        )
        report.score >= 80 -> SecurityHealthTone(
            containerColor = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            ringColor = colors.primary,
            polygon = MaterialShapes.Sunny,
            statusRes = Res.string.security_score_good,
        )
        report.score >= 55 -> SecurityHealthTone(
            containerColor = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
            ringColor = colors.tertiary,
            polygon = MaterialShapes.Cookie9Sided,
            statusRes = Res.string.security_score_fair,
        )
        else -> SecurityHealthTone(
            containerColor = colors.errorContainer,
            contentColor = colors.onErrorContainer,
            ringColor = colors.error,
            polygon = MaterialShapes.Cookie6Sided,
            statusRes = Res.string.security_score_needs_attention,
        )
    }
}

@Composable
internal fun SecurityCenterBody(
    report: PasswordSecurityReport,
    selectedIssue: PasswordSecurityIssue?,
    onSelectIssue: (PasswordSecurityIssue?) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    candidates: List<PasswordSecurityFinding>,
    findings: List<PasswordSecurityFinding>,
    onOpenEntry: (String) -> Unit,
    desktopLayout: Boolean,
    overviewScroll: LazyListState,
    detailScroll: LazyListState,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val desktop = desktopLayout || isDesktopUi
    val issueEntries = PasswordSecurityIssue.entries

    fun LazyListScope.inlineSearchField() {
        if (desktop) return
        if (candidates.isNotEmpty() || query.isNotEmpty()) {
            item(key = "security_inline_search") {
                NativeSearchField(
                    value = query,
                    onValueChange = { onQueryChange(it.take(256)) },
                    placeholder = stringResource(Res.string.search),
                    tag = "security_search",
                )
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val showDesktopSplit = desktopLayout && maxWidth >= 800.dp && fontScale <= 1.3f
        if (showDesktopSplit) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .testTag("security_analysis_desktop_split"),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Left overview & category rail
                Surface(
                    modifier = Modifier.width(356.dp).fillMaxHeight(),
                    shape = DesktopExpressive.pane,
                    color = colors.surfaceContainerLow,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = overviewScroll,
                            modifier = Modifier.fillMaxSize().testTag("security_analysis_categories"),
                            contentPadding = PaddingValues(start = 14.dp, top = 14.dp, end = 22.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            item(key = "desktop_hero") {
                                SecurityHeroCard(
                                    report = report,
                                    compact = true,
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                            item(key = "desktop_all_filter") {
                                SecurityAllFindingsCard(
                                    findingsCount = report.findings.size,
                                    selected = selectedIssue == null,
                                    onClick = { onSelectIssue(null) },
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                            item(key = "desktop_categories_heading") {
                                Text(
                                    text = stringResource(Res.string.security_risk_cards_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .padding(start = 6.dp, top = 2.dp, bottom = 6.dp)
                                        .semantics { heading() },
                                )
                            }
                            itemsIndexed(issueEntries, key = { _, issue -> issue.name }) { index, issue ->
                                SecurityIssueRow(
                                    issue = issue,
                                    count = securityIssueCount(report, issue),
                                    index = index,
                                    totalCount = issueEntries.size,
                                    selected = selectedIssue == issue,
                                    compact = true,
                                    onClick = { onSelectIssue(issue) },
                                )
                            }
                            item(key = "desktop_scope") {
                                SecurityScopeCard(
                                    report = report,
                                    compact = true,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                        if (isDesktopUi) {
                            DesktopListScrollbar(overviewScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }

                // Right findings detail pane
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = DesktopExpressive.pane,
                    color = colors.surfaceContainerLow,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = detailScroll,
                            modifier = Modifier.fillMaxSize().testTag("security_analysis_list"),
                            contentPadding = PaddingValues(start = 22.dp, top = 20.dp, end = 30.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            item(key = "desktop_detail_header") {
                                SecurityDetailHeaderBanner(
                                    selectedIssue = selectedIssue,
                                    findings = findings,
                                    showTitle = true,
                                    showLiveBadge = selectedIssue == null,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                )
                            }
                            inlineSearchField()
                            if (findings.isEmpty()) {
                                item(key = "desktop_detail_empty") {
                                    SecondarySettingsEmpty(
                                        text = stringResource(
                                            if (query.isBlank()) Res.string.kmp_security_category_empty
                                            else Res.string.no_results,
                                        ),
                                        icon = MonicaIcons.Field.security,
                                        emphasized = true,
                                    )
                                }
                            } else {
                                securityFindingRows(
                                    findings = findings,
                                    selectedIssue = selectedIssue,
                                    onOpenEntry = onOpenEntry,
                                )
                            }
                        }
                        if (isDesktopUi) {
                            DesktopListScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            }
        } else {
            val activeListState = if (selectedIssue == null) overviewScroll else detailScroll
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = activeListState,
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize()
                        .testTag("security_analysis_list"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 12.dp,
                        end = if (isDesktopUi) 24.dp else 16.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val issue = selectedIssue
                    if (issue == null) {
                        item(key = "overview_hero") {
                            SecurityHeroCard(
                                report = report,
                                compact = false,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        item(key = "overview_categories_heading") {
                            Text(
                                text = stringResource(Res.string.security_risk_cards_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                                modifier = Modifier
                                    .padding(start = 6.dp, bottom = 6.dp)
                                    .semantics { heading() },
                            )
                        }
                        item(key = "overview_categories_group") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                issueEntries.forEachIndexed { index, type ->
                                    SecurityIssueRow(
                                        issue = type,
                                        count = securityIssueCount(report, type),
                                        index = index,
                                        totalCount = issueEntries.size,
                                        selected = null,
                                        compact = false,
                                        onClick = { onSelectIssue(type) },
                                    )
                                }
                            }
                        }
                        if (!desktop) item(key = "overview_distribution") {
                            SecurityRiskBreakdownCard(
                                report = report,
                                onSelectIssue = onSelectIssue,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                        item(key = "overview_scope") {
                            SecurityScopeCard(
                                report = report,
                                compact = false,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    } else {
                        item(key = "detail_header") {
                            SecurityDetailHeaderBanner(
                                selectedIssue = issue,
                                findings = findings,
                                showTitle = false,
                                showLiveBadge = false,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                        }
                        inlineSearchField()
                        if (findings.isEmpty()) {
                            item(key = "detail_empty") {
                                SecondarySettingsEmpty(
                                    text = stringResource(
                                        if (query.isBlank()) Res.string.kmp_security_category_empty
                                        else Res.string.no_results,
                                    ),
                                    icon = MonicaIcons.Field.security,
                                    emphasized = true,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        } else {
                            securityFindingRows(
                                findings = findings,
                                selectedIssue = issue,
                                onOpenEntry = onOpenEntry,
                            )
                        }
                    }
                }
                if (isDesktopUi) {
                    DesktopListScrollbar(activeListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
internal fun SecurityScoreMedallion(
    report: PasswordSecurityReport,
    medallionSize: Dp,
    scoreTag: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = materialMotionEnabled()
    val tone = rememberSecurityHealthTone(report)
    val fontScale = LocalDensity.current.fontScale
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val colorSpec = if (motion) MaterialTheme.motionScheme.defaultEffectsSpec<Color>() else snap()
    val animatedBg by animateColorAsState(tone.containerColor, colorSpec, label = "score_medallion_bg")
    val animatedFg by animateColorAsState(tone.contentColor, colorSpec, label = "score_medallion_fg")
    val animatedRing by animateColorAsState(tone.ringColor, colorSpec, label = "score_medallion_ring")
    val bg = if (motion) animatedBg else tone.containerColor
    val fg = if (motion) animatedFg else tone.contentColor
    val ring = if (motion) animatedRing else tone.ringColor

    val targetSweep = if (report.totalPasswords == 0) 0f else (report.score.coerceIn(0, 100) / 100f)
    val animatedSweep by animateFloatAsState(
        targetValue = targetSweep,
        animationSpec = if (motion) spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "score_ring_sweep",
    )
    val sweepFraction = if (motion) animatedSweep else targetSweep

    val animatedScore by animateIntAsState(
        targetValue = report.score,
        animationSpec = if (motion) tween(durationMillis = 360, easing = FastOutSlowInEasing) else snap(),
        label = "score_display_value",
    )
    val displayedScore = if (motion) animatedScore else report.score

    var fromPolygon by remember { mutableStateOf(tone.polygon) }
    var toPolygon by remember { mutableStateOf(tone.polygon) }
    val morphAnim = remember { Animatable(1f) }
    LaunchedEffect(tone.polygon, motion) {
        if (tone.polygon === toPolygon) {
            if (!motion) morphAnim.snapTo(1f)
            return@LaunchedEffect
        }
        fromPolygon = toPolygon
        toPolygon = tone.polygon
        if (motion) {
            morphAnim.snapTo(0f)
            morphAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
            )
        } else {
            morphAnim.snapTo(1f)
        }
    }
    val morph = remember(fromPolygon, toPolygon) {
        if (fromPolygon === toPolygon) null else Morph(fromPolygon, toPolygon)
    }
    val staticShape = toPolygon.toShape()
    val progress = if (motion) morphAnim.value.coerceIn(0f, 1f) else 1f
    val activeShape = remember(morph, staticShape, progress) {
        if (morph != null && progress < 1f) MorphPolygonShape(morph, progress) else staticShape
    }
    val dirSign = if (rtl) -1f else 1f
    val ringTrackColor = colors.outlineVariant.copy(alpha = 0.28f)
    val ringStroke = if (medallionSize <= 68.dp) 2.6.dp else 3.2.dp
    val ringGap = if (medallionSize <= 68.dp) 10.dp else 14.dp
    val innerSize = (medallionSize - ringGap).coerceAtLeast(36.dp)

    Box(
        modifier = modifier.size(medallionSize),
        contentAlignment = Alignment.Center,
    ) {
        // Outer concentric progress arc ring
        Canvas(Modifier.fillMaxSize()) {
            val strokePx = ringStroke.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = ringTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (sweepFraction > 0.005f) {
                drawArc(
                    color = ring,
                    startAngle = -90f,
                    sweepAngle = 360f * sweepFraction.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }

        // Geometric morphing M3E polygon badge
        Box(
            modifier = Modifier
                .size(innerSize)
                .graphicsLayer {
                    rotationZ = if (motion) 14f * (1f - progress) * dirSign else 0f
                    shape = activeShape
                    clip = true
                }
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            val scoreStyle = when {
                medallionSize <= 68.dp -> MaterialTheme.typography.titleMedium
                fontScale >= 1.35f -> MaterialTheme.typography.titleLarge
                medallionSize <= 84.dp && fontScale > 1.15f -> MaterialTheme.typography.titleLarge
                medallionSize <= 84.dp -> MaterialTheme.typography.headlineMedium
                else -> MaterialTheme.typography.headlineLarge
            }
            Text(
                text = if (report.totalPasswords == 0) "—" else displayedScore.toString(),
                style = scoreStyle.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                softWrap = false,
                modifier = if (scoreTag != null) Modifier.testTag(scoreTag) else Modifier,
            )
        }
    }
}

@Composable
internal fun SecuritySegmentedHealthBar(
    totalPasswords: Int,
    atRiskCount: Int,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
) {
    val colors = MaterialTheme.colorScheme
    val motion = materialMotionEnabled()
    val targetRisk = if (totalPasswords <= 0) 0f else (atRiskCount.toFloat() / totalPasswords).coerceIn(0f, 1f)
    val animatedRisk by animateFloatAsState(
        targetValue = targetRisk,
        animationSpec = if (motion) MaterialTheme.motionScheme.defaultSpatialSpec() else snap(),
        label = "security_risk_ratio",
    )
    val riskFraction = if (motion) animatedRisk else targetRisk
    val emptyTrack = colors.surfaceContainerHighest
    val riskColor = colors.error
    val safeColor = colors.primary

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val corner = CornerRadius(size.height / 2f, size.height / 2f)
        if (totalPasswords <= 0) {
            drawRoundRect(color = emptyTrack, cornerRadius = corner)
            return@Canvas
        }
        val gap = if (riskFraction in 0.005f..0.995f) 4.dp.toPx() else 0f
        val available = (size.width - gap).coerceAtLeast(0f)
        val riskWidth = (available * riskFraction).coerceIn(0f, available)
        val safeWidth = (available - riskWidth).coerceAtLeast(0f)

        if (riskWidth > 0.5f) {
            drawRoundRect(
                color = riskColor,
                topLeft = Offset.Zero,
                size = Size(riskWidth, size.height),
                cornerRadius = corner,
            )
        }
        if (safeWidth > 0.5f) {
            drawRoundRect(
                color = safeColor,
                topLeft = Offset(riskWidth + gap, 0f),
                size = Size(safeWidth, size.height),
                cornerRadius = corner,
            )
        }
    }
}

@Composable
private fun SecurityHeroCard(
    report: PasswordSecurityReport,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val tone = rememberSecurityHealthTone(report)
    val cardShape = if (compact) RoundedCornerShape(22.dp) else RoundedCornerShape(28.dp)
    val surfaceColor = if (compact) colors.surfaceContainer else colors.surfaceContainerLow

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = cardShape,
        color = surfaceColor,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 16.dp else 20.dp, vertical = if (compact) 16.dp else 20.dp),
        ) {
            val stacked = !compact && (maxWidth < 430.dp || fontScale > 1.25f)
            val medallionSize = when {
                compact -> 80.dp
                fontScale >= 1.35f -> 108.dp
                else -> 92.dp
            }

            val summaryContent: @Composable (Alignment.Horizontal) -> Unit = { horizontalAlign ->
                val textAlign = if (horizontalAlign == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start
                Column(
                    horizontalAlignment = horizontalAlign,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(tone.statusRes),
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        textAlign = textAlign,
                    )
                    if (!isDesktopUi || report.totalPasswords == 0) Text(
                        text = if (report.findings.isEmpty()) {
                            stringResource(Res.string.security_no_accounts_need_attention)
                        } else {
                            stringResource(Res.string.security_accounts_need_attention, report.findings.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = textAlign,
                    )
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                    ) {
                        Text(
                            text = stringResource(Res.string.security_score_out_of_100),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 16.dp),
            ) {
                if (stacked) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SecurityScoreMedallion(
                            report = report,
                            medallionSize = medallionSize,
                            scoreTag = "security_analysis_score",
                        )
                        summaryContent(Alignment.CenterHorizontally)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 20.dp),
                    ) {
                        SecurityScoreMedallion(
                            report = report,
                            medallionSize = medallionSize,
                            scoreTag = "security_analysis_score",
                        )
                        Box(Modifier.weight(1f)) {
                            summaryContent(Alignment.Start)
                        }
                    }
                }

                if ((compact || isDesktopUi) && report.totalPasswords > 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SecuritySegmentedHealthBar(
                            totalPasswords = report.totalPasswords,
                            atRiskCount = report.findings.size,
                            height = 7.dp,
                        )
                        Text(
                            text = stringResource(
                                Res.string.kmp_security_distribution_counts,
                                report.findings.size,
                                (report.totalPasswords - report.findings.size).coerceAtLeast(0),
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

@Composable
private fun SecurityAllFindingsCard(
    findingsCount: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()

    val targetBg = when {
        selected -> colors.secondaryContainer
        isDesktopUi && hovered -> colors.surfaceContainerHigh
        else -> colors.surfaceContainer
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "security_all_bg",
    )
    val bg = if (motion) animatedBg else targetBg

    val targetRadius = if (selected) 20.dp else 14.dp
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "security_all_radius",
    )
    val shape = RoundedCornerShape(if (motion) animatedRadius else targetRadius)

    val badgeBg = if (selected) colors.primary else colors.surfaceContainerHighest
    val badgeFg = if (selected) colors.onPrimary else colors.onSurfaceVariant

    Surface(
        onClick = onClick,
        shape = shape,
        color = bg,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .hoverable(interactionSource)
            .testTag("security_analysis_all")
            .semantics { this.selected = selected },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(
                        color = if (selected) colors.primary else colors.primaryContainer,
                        shape = MaterialShapes.Cookie9Sided.toShape(),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = if (selected) colors.onPrimary else colors.onPrimaryContainer,
                )
            }
            Text(
                text = stringResource(Res.string.desktop_analysis_all),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = CircleShape,
                color = badgeBg,
                contentColor = badgeFg,
            ) {
                Text(
                    text = findingsCount.toString(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun SecurityIssueRow(
    issue: PasswordSecurityIssue,
    count: Int,
    index: Int,
    totalCount: Int,
    selected: Boolean?,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val desktopMotion = desktopMotionEnabled()
    val isSelected = selected == true
    val flagged = count > 0

    val rowShape = rememberConnectedRowShape(
        index = index,
        count = totalCount,
        interactionSource = interactionSource,
        selected = isSelected,
        outerRadius = if (compact) 20.dp else 24.dp,
        innerRadius = 6.dp,
        pressedRadius = 14.dp,
        selectedRadius = 18.dp,
    )

    val targetBg = when {
        isSelected -> colors.secondaryContainer
        isDesktopUi && hovered -> colors.surfaceContainerHigh
        compact -> colors.surfaceContainer
        else -> colors.surfaceContainerLow
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (desktopMotion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "security_issue_row_bg",
    )
    val bg = if (desktopMotion) animatedBg else targetBg

    val (badgeBg, badgeFg) = securityIssueToneColors(issue, flagged = flagged, selected = isSelected)
    val titleColor = if (isSelected) colors.onSecondaryContainer else colors.onSurface
    val descColor = if (isSelected) colors.onSecondaryContainer.copy(alpha = 0.80f) else colors.onSurfaceVariant

    val polygon = remember(issue) { securityIssuePolygon(issue) }
    val polygonShape = polygon.toShape()

    Surface(
        onClick = onClick,
        shape = rowShape,
        color = bg,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interactionSource)
            .testTag("security_issue_${issue.name}")
            .then(if (selected == null) Modifier else Modifier.semantics { this.selected = selected }),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (compact) 56.dp else 72.dp)
                .padding(horizontal = 14.dp, vertical = if (compact) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 38.dp else 42.dp)
                    .background(badgeBg, polygonShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = securityIssueIcon(issue),
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 19.dp else 21.dp),
                    tint = badgeFg,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = securityIssueTitle(issue),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (flagged || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compact) Text(
                    text = securityIssueDescription(issue),
                    style = MaterialTheme.typography.bodySmall,
                    color = descColor,
                )
            }
            Surface(
                shape = CircleShape,
                color = if (isSelected) colors.primary else badgeBg,
                contentColor = if (isSelected) colors.onPrimary else badgeFg,
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (!compact) Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SecurityRiskBreakdownCard(
    report: PasswordSecurityReport,
    onSelectIssue: (PasswordSecurityIssue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = materialMotionEnabled()
    val fontScale = LocalDensity.current.fontScale
    val issues = PasswordSecurityIssue.entries
    val counts = remember(report) { issues.map { securityIssueCount(report, it) } }
    val maxCount = (counts.maxOrNull() ?: 0).coerceAtLeast(1)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(Res.string.kmp_security_distribution),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecuritySegmentedHealthBar(
                    totalPasswords = report.totalPasswords,
                    atRiskCount = report.findings.size,
                    height = 10.dp,
                )
                Text(
                    text = stringResource(
                        Res.string.kmp_security_distribution_counts,
                        report.findings.size,
                        (report.totalPasswords - report.findings.size).coerceAtLeast(0),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                )
            }

            // Expressive 4-column category bars with fixed track height (prevents vertical layout jumps)
            if (fontScale <= 1.45f) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    issues.forEachIndexed { index, issue ->
                        val count = counts[index]
                        val flagged = count > 0
                        val ratio = if (count == 0) 0f else count.toFloat() / maxCount
                        val (activeFill, activeText) = securityIssueToneColors(issue, flagged = flagged, selected = false)
                        val targetBarHeight = 14.dp + (42.dp * ratio)
                        val animatedBarHeight by animateDpAsState(
                            targetValue = targetBarHeight,
                            animationSpec = if (motion) spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow) else snap(),
                            label = "risk_bar_h_$index",
                        )
                        val barHeight = if (motion) animatedBarHeight else targetBarHeight
                        val barFill = if (flagged) activeFill else colors.surfaceContainerHigh

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { onSelectIssue(issue) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(80.dp),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = count.toString(),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = if (flagged) activeText else colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(barHeight.coerceIn(14.dp, 56.dp))
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(barFill),
                                    )
                                }
                            }
                            Text(
                                text = securityIssueTitle(issue),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityScopeCard(
    report: PasswordSecurityReport,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (compact) RoundedCornerShape(18.dp) else if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = if (compact) colors.surfaceContainer else colors.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 12.dp else 16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 32.dp else 36.dp)
                    .background(colors.surfaceContainerHigh, MaterialShapes.Clover4Leaf.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MonicaIcons.Settings.storage,
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 16.dp else 18.dp),
                    tint = colors.primary,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(Res.string.security_analysis_scope_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    text = stringResource(Res.string.kmp_security_scope, report.totalPasswords),
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
                Text(
                    text = stringResource(Res.string.kmp_security_scope_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SecurityDetailHeaderBanner(
    selectedIssue: PasswordSecurityIssue?,
    findings: List<PasswordSecurityFinding>,
    showTitle: Boolean,
    showLiveBadge: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val flagged = findings.isNotEmpty()
    val polygon = remember(selectedIssue) {
        selectedIssue?.let(::securityIssuePolygon) ?: MaterialShapes.Sunny
    }
    val icon = selectedIssue?.let(::securityIssueIcon) ?: Icons.Default.Shield
    val (badgeBg, badgeFg) = if (selectedIssue != null) {
        securityIssueToneColors(selectedIssue, flagged = flagged, selected = false)
    } else if (flagged) {
        colors.primaryContainer to colors.onPrimaryContainer
    } else {
        colors.surfaceContainerHigh to colors.onSurfaceVariant
    }
    val reuseGroupCount = remember(selectedIssue, findings) {
        if (selectedIssue == PasswordSecurityIssue.REUSED) {
            findings.mapNotNull { it.reuseGroup }.distinct().size
        } else {
            0
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = if (showTitle) Color.Transparent else colors.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (showTitle) 4.dp else 18.dp, vertical = if (showTitle) 6.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(badgeBg, polygon.toShape()),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = badgeFg,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (showTitle) {
                        Text(
                            text = selectedIssue?.let { securityIssueTitle(it) }
                                ?: stringResource(Res.string.desktop_analysis_all),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                    }
                    Text(
                        text = selectedIssue?.let { securityIssueDescription(it) }
                            ?: stringResource(Res.string.desktop_analysis_live),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (showTitle) {
                    DesktopMetaPill(
                        label = findings.size.toString(),
                        containerColor = badgeBg,
                        contentColor = badgeFg,
                    )
                }
            }

            if (!showTitle || reuseGroupCount > 0 || showLiveBadge) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!showTitle && reuseGroupCount == 0) DesktopMetaPill(
                    label = stringResource(Res.string.security_issue_simple_count_subtitle, findings.size),
                    containerColor = if (flagged) badgeBg else colors.surfaceContainerHigh,
                    contentColor = if (flagged) badgeFg else colors.onSurfaceVariant,
                )
                if (reuseGroupCount > 0) {
                    DesktopMetaPill(
                        label = stringResource(
                            Res.string.security_issue_duplicate_password_subtitle,
                            reuseGroupCount,
                            findings.size,
                        ),
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                        icon = MonicaIcons.Action.copy,
                    )
                }
                if (showLiveBadge) {
                    DesktopMetaPill(
                        label = stringResource(Res.string.security_analysis_realtime),
                        containerColor = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        icon = MonicaIcons.Field.security,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.securityFindingRows(
    findings: List<PasswordSecurityFinding>,
    selectedIssue: PasswordSecurityIssue?,
    onOpenEntry: (String) -> Unit,
) {
    if (selectedIssue != PasswordSecurityIssue.REUSED) {
        itemsIndexed(findings, key = { _, it -> it.entryId }) { index, finding ->
            SecurityFindingCard(
                finding = finding,
                selectedIssue = selectedIssue,
                index = index,
                groupSize = findings.size,
                onOpenEntry = onOpenEntry,
            )
        }
        return
    }
    val groups = findings.groupBy { it.reuseGroup }
    groups.keys.filterNotNull().sorted().forEach { number ->
        val members = groups.getValue(number)
        item(key = "reuse_group_header_$number") {
            SecurityReuseGroupHeader(
                groupNumber = number,
                memberCount = members.size,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
            )
        }
        itemsIndexed(members, key = { _, it -> it.entryId }) { index, finding ->
            SecurityFindingCard(
                finding = finding,
                selectedIssue = selectedIssue,
                index = index,
                groupSize = members.size,
                onOpenEntry = onOpenEntry,
            )
        }
    }
    val ungrouped = groups[null].orEmpty()
    if (ungrouped.isNotEmpty()) {
        itemsIndexed(ungrouped, key = { _, it -> it.entryId }) { index, finding ->
            SecurityFindingCard(
                finding = finding,
                selectedIssue = selectedIssue,
                index = index,
                groupSize = ungrouped.size,
                onOpenEntry = onOpenEntry,
                modifier = if (index == 0) Modifier.padding(top = 10.dp) else Modifier,
            )
        }
    }
}

@Composable
private fun SecurityReuseGroupHeader(
    groupNumber: Int,
    memberCount: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(colors.errorContainer, MaterialShapes.Cookie7Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = groupNumber.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = colors.onErrorContainer,
                maxLines = 1,
            )
        }
        Text(
            text = stringResource(Res.string.security_reuse_group, groupNumber, memberCount),
            modifier = Modifier
                .weight(1f)
                .testTag("security_reuse_group_$groupNumber")
                .semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = colors.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SecurityFindingCard(
    finding: PasswordSecurityFinding,
    selectedIssue: PasswordSecurityIssue?,
    index: Int,
    groupSize: Int,
    onOpenEntry: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()

    val cardShape = rememberConnectedRowShape(
        index = index,
        count = groupSize,
        interactionSource = interactionSource,
        outerRadius = if (desktop) 20.dp else 22.dp,
        innerRadius = 6.dp,
        pressedRadius = 14.dp,
    )

    val targetBg = when {
        desktop && hovered -> colors.surfaceContainerHigh
        desktop -> colors.surfaceContainerLowest
        else -> colors.surfaceContainerLow
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "security_finding_row_bg",
    )
    val bg = if (motion) animatedBg else targetBg

    val primaryIssue = selectedIssue ?: remember(finding.issues) {
        PasswordSecurityIssue.entries.firstOrNull { it in finding.issues } ?: PasswordSecurityIssue.WEAK
    }
    val (leadBg, leadFg) = securityIssueToneColors(primaryIssue, flagged = true, selected = false)

    Surface(
        onClick = { onOpenEntry(finding.entryId) },
        shape = cardShape,
        color = bg,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .hoverable(interactionSource)
            .testTag("security_entry_${finding.entryId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(leadBg, securityIssuePolygon(primaryIssue).toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = securityIssueIcon(primaryIssue),
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = leadFg,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = finding.title.ifBlank { stringResource(Res.string.global_fill_unnamed) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PasswordSecurityIssue.entries
                        .filter { it in finding.issues }
                        .forEach { issue ->
                            val (pillBg, pillFg) = securityIssueToneColors(issue, flagged = true, selected = false)
                            Surface(
                                shape = CircleShape,
                                color = pillBg,
                                contentColor = pillFg,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (desktop && hovered) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}

internal fun securityIssueCount(
    report: PasswordSecurityReport,
    issue: PasswordSecurityIssue,
): Int {
    val fromFindings = report.findings.count { issue in it.issues }
    if (fromFindings > 0 || report.findings.isNotEmpty()) return fromFindings
    return when (issue) {
        PasswordSecurityIssue.WEAK -> report.weakCount
        PasswordSecurityIssue.REUSED -> report.reusedCount
        PasswordSecurityIssue.STALE -> report.staleCount
        PasswordSecurityIssue.INSECURE_WEBSITE -> report.insecureWebsiteCount
    }
}

@Composable
internal fun securityIssueToneColors(
    issue: PasswordSecurityIssue,
    flagged: Boolean,
    selected: Boolean,
): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    if (!flagged) {
        return if (selected) {
            colors.primaryContainer to colors.onPrimaryContainer
        } else {
            colors.surfaceContainerHighest to colors.onSurfaceVariant
        }
    }
    return when (issue) {
        PasswordSecurityIssue.WEAK,
        PasswordSecurityIssue.REUSED,
        -> colors.errorContainer to colors.onErrorContainer
        PasswordSecurityIssue.STALE,
        PasswordSecurityIssue.INSECURE_WEBSITE,
        -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
}

@Composable
internal fun securityIssueTitle(issue: PasswordSecurityIssue): String = stringResource(
    when (issue) {
        PasswordSecurityIssue.WEAK -> Res.string.kmp_security_weak
        PasswordSecurityIssue.REUSED -> Res.string.duplicate_passwords
        PasswordSecurityIssue.STALE -> Res.string.kmp_security_stale
        PasswordSecurityIssue.INSECURE_WEBSITE -> Res.string.kmp_security_http
    },
)

@Composable
internal fun securityIssueDescription(issue: PasswordSecurityIssue): String = stringResource(
    when (issue) {
        PasswordSecurityIssue.WEAK -> Res.string.kmp_security_weak_description
        PasswordSecurityIssue.REUSED -> Res.string.kmp_security_reused_description
        PasswordSecurityIssue.STALE -> Res.string.kmp_security_stale_description
        PasswordSecurityIssue.INSECURE_WEBSITE -> Res.string.kmp_security_http_description
    },
)

internal fun securityIssueIcon(issue: PasswordSecurityIssue): ImageVector = when (issue) {
    PasswordSecurityIssue.WEAK -> MonicaIcons.Field.key
    PasswordSecurityIssue.REUSED -> MonicaIcons.Action.copy
    PasswordSecurityIssue.STALE -> MonicaIcons.Action.history
    PasswordSecurityIssue.INSECURE_WEBSITE -> MonicaIcons.Field.website
}

internal fun securityIssuePolygon(issue: PasswordSecurityIssue): RoundedPolygon = when (issue) {
    PasswordSecurityIssue.WEAK -> MaterialShapes.SoftBurst
    PasswordSecurityIssue.REUSED -> MaterialShapes.Cookie7Sided
    PasswordSecurityIssue.STALE -> MaterialShapes.Clover4Leaf
    PasswordSecurityIssue.INSECURE_WEBSITE -> MaterialShapes.Cookie6Sided
}
