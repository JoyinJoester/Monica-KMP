package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.ceil
import kotlin.math.floor
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.wallet_stack_classic
import monica_kmp.composeapp.generated.resources.wallet_stack_layered
import org.jetbrains.compose.resources.stringResource

// Embedded faces keep their own attachment reader while sharing the stack's header layout.
internal val LocalWalletStackCompact = staticCompositionLocalOf { false }
internal val WalletLayeredHeaderHeight = 52.dp

internal data class WalletLayeredDeck(
    val top: Float,
    val bottom: Float,
    val cardHeight: Float,
    val gap: Float,
    val lastIndex: Int,
) {
    private val height = cardHeight + lastIndex * gap
    private val start = (bottom - height).coerceAtLeast(top)
    val overflow = (height - (bottom - top)).coerceAtLeast(0f)

    fun targetShift(slot: Int): Float {
        val desiredTop = top + (bottom - top - cardHeight).coerceAtLeast(0f) * 0.35f
        return (start + slot * gap - desiredTop).coerceIn(0f, overflow)
    }

    // Keep one extra header at either edge so a fling never reveals an empty frame.
    fun visibleRange(shift: Float): IntRange {
        val offset = shift.coerceIn(0f, overflow)
        val first = floor(offset / gap).toInt()
        val last = ceil((bottom - start + offset) / gap).toInt()
        return (first - 1).coerceIn(0, lastIndex)..(last + 1).coerceIn(0, lastIndex)
    }

    fun pose(slot: Int, shift: Float, left: Float, classic: WalletStackPose, blend: Float): WalletStackPose {
        if (blend == 0f) return classic
        val y = start - shift.coerceIn(0f, overflow) + slot * gap
        return WalletStackPose(
            x = lerp(classic.x, left, blend),
            y = lerp(classic.y, y, blend),
            scale = lerp(classic.scale, 1f, blend),
            alpha = lerp(classic.alpha, 1f, blend),
        )
    }
}

@Composable
internal fun WalletStackStyleSwitcher(
    layered: Boolean,
    enabled: Boolean,
    showIcons: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false, true).forEach { mode ->
            val active = layered == mode
            val outer = 24.dp
            val inner = 6.dp
            val shape = when {
                active -> CircleShape
                mode -> RoundedCornerShape(inner, outer, outer, inner)
                else -> RoundedCornerShape(outer, inner, inner, outer)
            }
            Surface(
                selected = active,
                onClick = { if (!active) onSelect(mode) },
                enabled = enabled,
                shape = shape,
                color = if (active) colors.primary else colors.surfaceContainerHigh,
                contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant,
                modifier = if (active) Modifier else Modifier.testTag("wallet_stack_style"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (showIcons) 12.dp else 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showIcons) {
                        Icon(
                            imageVector = if (mode) Icons.Rounded.Layers else Icons.Rounded.ViewCarousel,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = stringResource(if (mode) Res.string.wallet_stack_layered else Res.string.wallet_stack_classic),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
