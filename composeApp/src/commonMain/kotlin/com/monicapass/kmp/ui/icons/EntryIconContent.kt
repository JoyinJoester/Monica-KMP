package com.monicapass.kmp.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.decodeImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal data class ResolvedEntryIcon(val brand: String? = null, val emoji: String? = null, val embeddedImage: String? = null, val explicit: Boolean = false) {
    val matched: Boolean get() = explicit || brand != null || emoji != null
}

internal fun resolveEntryIcon(type: String, value: String?, website: String = "", title: String = "", appPackageName: String = "", fallbackBrand: String? = null): ResolvedEntryIcon {
    if (type != VaultEntry.ICON_TYPE_NONE && !value.isNullOrBlank()) {
        val brand = value.trim().lowercase().replace(" ", "").takeIf { type == VaultEntry.ICON_TYPE_SIMPLE && it in BrandIconCatalog.slugs }
        val embedded = value.takeIf { it.startsWith("data:image/") && ";base64," in it && it.length <= 350_000 }
        return ResolvedEntryIcon(brand, normalizeEmojiIcon(value).takeIf { type == "EMOJI" }, embedded, explicit = true)
    }
    return ResolvedEntryIcon(brand = resolveAutomaticBrandIcon(website, title, appPackageName) ?: fallbackBrand?.takeIf { it in BrandIconCatalog.slugs })
}

/** Shared artwork for editor buttons and cards. Explicit unknown references are left untouched. */
@Composable
internal fun EntryIconContent(
    type: String, value: String?, website: String = "", title: String = "", appPackageName: String = "",
    fallbackBrand: String? = null, defaultIcon: ImageVector = MonicaIcons.Field.key,
    modifier: Modifier = Modifier, size: Dp = 24.dp, initialWhenUnmatched: Boolean = false,
    contentDescription: String? = null,
) {
    val resolved = remember(type, value, website, title, appPackageName, fallbackBrand) { resolveEntryIcon(type, value, website, title, appPackageName, fallbackBrand) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var bitmap by remember(resolved, dark) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(resolved, dark) {
        bitmap = resolved.brand?.let { BrandIconBitmaps.load(it, dark) } ?: resolved.embeddedImage?.let { decodeEmbeddedIcon(it) }
    }
    Box(modifier.size(size).then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier), contentAlignment = Alignment.Center) {
        when {
            bitmap != null -> Image(checkNotNull(bitmap), null, Modifier.size(size).testTag(if (resolved.brand != null) "entry_icon_brand_${resolved.brand}" else "entry_icon_embedded"))
            resolved.emoji != null -> EmojiIconText(resolved.emoji, size, Modifier.testTag("entry_icon_emoji"))
            !resolved.matched && initialWhenUnmatched -> Text((offlineWebsiteHost(website).removePrefix("www.").ifBlank { title }.firstOrNull(Char::isLetterOrDigit)?.uppercaseChar() ?: '?').toString(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("entry_icon_initial"))
            else -> Icon(defaultIcon, null, Modifier.size(size).testTag("entry_icon_default"))
        }
    }
}

/** Bounded cache holds public bundled art only, never user-supplied bytes. */
@OptIn(ExperimentalResourceApi::class)
internal object BrandIconBitmaps {
    private val mutex = Mutex()
    private val cache = linkedMapOf<String, ImageBitmap>()
    suspend fun load(slug: String, dark: Boolean): ImageBitmap? = withContext(Dispatchers.Default) {
        val path = BrandIconCatalog.assetPath(slug, dark) ?: return@withContext null
        mutex.withLock {
            cache.remove(path)?.also { cache[path] = it } ?: try {
                val bytes = Res.readBytes(path)
                val bitmap = try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
                bitmap?.also { cache[path] = it; while (cache.size > 80) cache.remove(cache.keys.first()) }
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        }
    }
}

@OptIn(ExperimentalEncodingApi::class)
private suspend fun decodeEmbeddedIcon(value: String): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        val bytes = Base64.Default.decode(value.substringAfter(";base64,"))
        try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
}
