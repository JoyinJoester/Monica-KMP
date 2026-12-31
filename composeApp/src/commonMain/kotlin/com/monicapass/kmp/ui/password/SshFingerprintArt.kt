package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlin.io.encoding.Base64

/** Draw only a fingerprint that matches the current OpenSSH public blob. */
internal fun sshFingerprintArt(publicKey: String, fingerprint: String): String? {
    if (publicKey.length !in 1..16384 || !fingerprint.startsWith("SHA256:")) return null
    val parts = publicKey.trim().split(Regex("\\s+"), limit = 3)
    val encoded = parts.getOrNull(1) ?: return null
    val blob = try { Base64.Default.decode(encoded) } catch (_: IllegalArgumentException) { return null }
    val type = parts.first().encodeToByteArray()
    if (type.size !in 1..128 || blob.size <= type.size + 4) return null
    if (!blob.copyOfRange(0, 4).contentEquals(byteArrayOf(0, 0, 0, type.size.toByte())) ||
        !blob.copyOfRange(4, 4 + type.size).contentEquals(type)) return null
    val digest = passwordContentSha256(blob)
    if ("SHA256:" + Base64.Default.encode(digest).trimEnd('=') != fingerprint) return null

    // OpenSSH randomart: four diagonal moves per byte, least significant pair first.
    val symbols = " .o+=*BOX@%&#/^"
    val board = Array(9) { IntArray(17) }
    var x = 8
    var y = 4
    for (byte in digest) {
        var moves = byte.toInt()
        repeat(4) {
            x = (x + if (moves and 1 == 0) -1 else 1).coerceIn(0, 16)
            y = (y + if (moves and 2 == 0) -1 else 1).coerceIn(0, 8)
            board[y][x]++
            moves = moves ushr 2
        }
    }
    val rows = board.map { counts -> CharArray(17) { symbols[counts[it].coerceAtMost(symbols.lastIndex)] } }
    rows[4][8] = 'S'
    rows[y][x] = 'E'
    return rows.joinToString("\n") { it.concatToString() }
}

@Composable
internal fun SshFingerprintPanel(publicKey: String, fingerprint: String, field: @Composable () -> Unit) {
    val art = remember(publicKey, fingerprint) { sshFingerprintArt(publicKey, fingerprint) }
    if (art == null) {
        field()
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("ssh_fingerprint_panel")) {
        val diagramWidth = 176.dp
        val gap = 14.dp
        val minTextWidth = 212.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth >= diagramWidth + gap + minTextWidth) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                Box(Modifier.weight(1f)) { field() }
                FingerprintGrid(art, Modifier.width(diagramWidth))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                field()
                FingerprintGrid(art, Modifier.widthIn(max = 212.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FingerprintGrid(art: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    // Keep every OpenSSH cell in its original column, including the start and end markers.
    val grid = remember(art, colors) {
        buildAnnotatedString {
            for (cell in art) {
                when (cell) {
                    ' ' -> withStyle(SpanStyle(color = colors.onSurfaceVariant.copy(alpha = .22f))) { append('·') }
                    'S', 'E' -> withStyle(SpanStyle(color = colors.onPrimary, background = colors.primary, fontWeight = FontWeight.Bold)) { append(cell) }
                    else -> append(cell)
                }
            }
        }
    }
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerHighest) {
        BoxWithConstraints(Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
            // A fixed-aspect diagram. The adjacent copyable fingerprint follows text scaling.
            val cell = with(LocalDensity.current) { (maxWidth / 17).coerceAtMost(11.dp).toSp() }
            Text(grid, color = colors.onSurface, softWrap = false, modifier = Modifier.testTag("ssh_fingerprint_art"),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace,
                    fontSize = cell * 1.36f, lineHeight = cell * 1.45f, letterSpacing = cell * .12f,
                    textDirection = TextDirection.Ltr, fontWeight = FontWeight.SemiBold))
        }
    }
}
