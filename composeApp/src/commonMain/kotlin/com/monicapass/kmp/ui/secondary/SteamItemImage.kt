package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.preparePhotoImport
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val steamImageDecodeSlots = Semaphore(2)

@Composable
internal fun SteamItemImage(state: VaultAppState, url: String, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, state, url, state.steamForeground, state.desktopSessionVersion) {
        value = null
        if (state.steamForeground && state.isUnlocked && url.isNotBlank()) {
            var bytes: ByteArray? = null
            try {
                bytes = state.steamItemImage(url)
                bytes?.let { data -> steamImageDecodeSlots.withPermit { preparePhotoImport(data) }?.let { prepared ->
                    value = prepared.preview
                    prepared.pixels.fill(0)
                } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
            finally { bytes?.fill(0) }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Icon(MonicaIcons.Field.security, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
