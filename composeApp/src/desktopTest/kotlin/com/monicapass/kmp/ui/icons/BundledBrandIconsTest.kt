package com.monicapass.kmp.ui.icons

import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalResourceApi::class)
class BundledBrandIconsTest {
    @Test fun allPackagedImagesMatchTheAuditedSourceManifestAndDecode() = runBlocking {
        val rows = Res.readBytes("files/stratum_icons/manifest.tsv").decodeToString().trim().lines()
        assertEquals(1078, rows.size)
        assertEquals(bundledBrandIconPaths.toSet(), rows.map { it.substringBefore('\t') }.toSet())
        rows.forEach { line ->
            val (path, sha, size) = line.split('\t')
            val bytes = Res.readBytes("files/stratum_icons/$path")
            assertEquals(size.toInt(), bytes.size, path)
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(sha, actual, path)
            val image = assertNotNull(ImageIO.read(ByteArrayInputStream(bytes)), path)
            assertTrue(image.width > 0 && image.height > 0, path)
        }
        assertTrue(Res.readBytes("files/licenses/stratum-GPL-3.0.txt").decodeToString().contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(Res.readBytes("files/licenses/unicode-emoji-license.txt").decodeToString().contains("UNICODE"))
    }

    @Test fun lightAndDarkArtworkDecodeFromDifferentOriginalVariants() = runBlocking {
        val light = assertNotNull(BrandIconBitmaps.load("github", false))
        val dark = assertNotNull(BrandIconBitmaps.load("github", true))
        assertEquals(light.width, dark.width)
        assertEquals(light.height, dark.height)
        assertFalse(Res.readBytes(BrandIconCatalog.assetPath("github", false)!!).contentEquals(Res.readBytes(BrandIconCatalog.assetPath("github", true)!!)))
        assertNull(BrandIconBitmaps.load("../../private-file", false))
    }
}
