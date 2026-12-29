package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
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
internal fun SshFingerprintArt(publicKey: String, fingerprint: String) {
    val art = remember(publicKey, fingerprint) { sshFingerprintArt(publicKey, fingerprint) } ?: return
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Text(art, fontFamily = FontFamily.Monospace, softWrap = false,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("ssh_fingerprint_art"))
        }
    }
}
