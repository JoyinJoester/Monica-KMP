package com.monicapass.kmp.platform

import com.monicapass.kmp.KmpBuildInfo
import kotlin.test.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*

class JvmUpdateDeliveryTest {
    private val repository = KmpBuildInfo.RELEASE_REPOSITORY
    private val releaseBase = "https://github.com/$repository/releases"

    @Test fun ordersVersionsWithoutTreatingUnrelatedLabelsAsVersions() {
        assertTrue(compareReleaseVersions("v1.2.10", "1.2.9") > 0)
        assertEquals(0, compareReleaseVersions("1.2", "v1.2.0+build.7"))
        assertTrue(compareReleaseVersions("1.2.0", "1.2.0-rc.10") > 0)
        assertTrue(compareReleaseVersions("1.2.0-rc.10", "1.2.0-rc.2") > 0)
        assertTrue(compareReleaseVersions("999999999999999999.0.0", "2.0.0") > 0)
        listOf("stable", "release-1.2", "v1.2.0/extra", "1.02.0", "1.2.0-rc.01").forEach {
            assertFailsWith<IllegalArgumentException> { compareReleaseVersions(it, "1.0.0") }
        }
    }

    @Test fun windowsUsesIndependentRepositoryAndNeverOffersAndroidApk() = runTest {
        val transport = FakeUpdateTransport(release(assets = listOf(asset("Monica-KMP-universal.apk"), asset("Monica KMP-1.3.0.msi"))))
        val result = JvmUpdateDelivery(transport, platform = UpdatePlatform.WINDOWS_X64).checkLatestRelease("1.2.0").getOrThrow()
        assertTrue(result.isUpdateAvailable)
        assertEquals("Monica KMP-1.3.0.msi", result.assetName)
        assertEquals("$releaseBase/download/v1.3.0/Monica%20KMP-1.3.0.msi", result.downloadUrl)
        assertEquals("https://api.github.com/repos/$repository/releases/latest", transport.request.url)
        assertEquals("GET", transport.request.method)
        assertFalse(transport.request.url.contains("Monica-Pass/Monica/"))
    }

    @Test fun androidOnlyOffersUniversalOrUnqualifiedKmpApk() = runTest {
        val transport = FakeUpdateTransport(release(assets = listOf(asset("Monica-KMP-arm64.apk"), asset("Monica-KMP-universal.apk"), asset("Monica-KMP.msi"))))
        val result = JvmUpdateDelivery(transport, platform = UpdatePlatform.ANDROID).checkLatestRelease("1.0.0").getOrThrow()
        assertEquals("Monica-KMP-universal.apk", result.assetName)
        assertTrue(result.isUpdateAvailable)
    }

    @Test fun linuxOffersOnlyTheMatchingDebianArchitecture() = runTest {
        val artifacts = listOf(asset("Monica-KMP-linux-amd64.deb"), asset("Monica-KMP-linux-arm64.deb"),
            asset("Monica-KMP-macos-arm64.dmg"), asset("Monica-KMP-universal.apk"))
        for ((platform, name) in listOf(UpdatePlatform.LINUX_X64 to "Monica-KMP-linux-amd64.deb", UpdatePlatform.LINUX_ARM64 to "Monica-KMP-linux-arm64.deb")) {
            val result = JvmUpdateDelivery(FakeUpdateTransport(release(assets = artifacts)), platform = platform).checkLatestRelease("1.0.0").getOrThrow()
            assertEquals(name, result.assetName)
            assertTrue(result.isUpdateAvailable)
        }
        for (name in listOf("Monica-KMP.deb", "Monica-KMP-linux-x86.deb", "Monica-KMP-linux-arm64-amd64.deb")) {
            assertNull(JvmUpdateDelivery(FakeUpdateTransport(release(assets = listOf(asset(name)))), platform = UpdatePlatform.LINUX_X64)
                .checkLatestRelease("1.0.0").getOrThrow().assetName)
        }
    }

    @Test fun missingOrAmbiguousPlatformArtifactsNeverReportAnInstallableUpdate() = runTest {
        listOf(
            listOf(asset("Monica-KMP-universal.apk")), listOf(asset("Monica-KMP-arm64.msi")),
            listOf(asset("Monica-KMP-x86.msi")), listOf(asset("Monica-KMP.msi", size = 0)),
            listOf(asset("Monica-KMP.msi"), asset("Monica-KMP-windows-x64.msi")),
        ).forEach { assets ->
            val result = JvmUpdateDelivery(FakeUpdateTransport(release(assets = assets))).checkLatestRelease("1.0.0").getOrThrow()
            assertTrue(result.channelAvailable)
            assertFalse(result.isUpdateAvailable)
            assertNull(result.downloadUrl)
        }
    }

    @Test fun rejectsOriginalAndroidForeignReleaseAndPreviewChannel() = runTest {
        listOf(
            release(url = "https://github.com/Monica-Pass/Monica/releases/tag/v1.3.0"),
            release(url = "https://github.com.evil.test/$repository/releases/tag/v1.3.0"),
            release(url = "$releaseBase/tag/v1.3.0?redirect=elsewhere"),
            release(draft = true), release(prerelease = true), release(tag = "v1.3.0-rc.1"), release(tag = "nightly"),
        ).forEach { response ->
            assertTrue(JvmUpdateDelivery(FakeUpdateTransport(response)).checkLatestRelease("1.0.0").isFailure)
        }
    }

    @Test fun rejectsForeignOrAmbiguousDownloadLocations() = runTest {
        listOf("https://github.com/other/project/releases/download/v1.3.0/Monica-KMP.msi",
            "$releaseBase/download/v1.2.0/Monica-KMP.msi", "$releaseBase/download/v1.3.0/Monica-KMP.msi?redirect=evil",
            "https://github.com@evil.test/$repository/releases/download/v1.3.0/Monica-KMP.msi",
            "http://github.com/$repository/releases/download/v1.3.0/Monica-KMP.msi",
            "$releaseBase/download/v1.3.0/different.msi").forEach { url ->
            val result = JvmUpdateDelivery(FakeUpdateTransport(release(assets = listOf(asset("Monica-KMP.msi", url))))).checkLatestRelease("1.0.0").getOrThrow()
            assertNull(result.downloadUrl)
            assertFalse(result.isUpdateAvailable)
        }
    }

    @Test fun unavailableChannelIsNotReportedAsUpToDate() = runTest {
        val result = JvmUpdateDelivery(FakeUpdateTransport(UpdateHttpResponse(404))).checkLatestRelease("1.0.0").getOrThrow()
        assertFalse(result.channelAvailable)
        assertFalse(result.isUpdateAvailable)
        assertNull(result.downloadUrl)
        assertEquals(releaseBase, result.releaseUrl)
    }

    @Test fun networkFailuresAndCancellationRemainDistinct() = runTest {
        assertTrue(JvmUpdateDelivery(FakeUpdateTransport(UpdateHttpResponse(503))).checkLatestRelease("1.0.0").isFailure)
        assertTrue(JvmUpdateDelivery(FakeUpdateTransport(UpdateHttpResponse(200, "{}".encodeToByteArray()))).checkLatestRelease("1.0.0").isFailure)
        assertFailsWith<CancellationException> {
            JvmUpdateDelivery(UpdateHttpTransport { throw CancellationException("cancel") }).checkLatestRelease("1.0.0")
        }
    }

    @Test fun equalAndOlderReleasesDoNotOfferDowngrades() = runTest {
        for (current in listOf("1.3.0", "1.4.0")) {
            assertFalse(JvmUpdateDelivery(FakeUpdateTransport(release())).checkLatestRelease(current).getOrThrow().isUpdateAvailable)
        }
    }

    private fun asset(name: String, url: String = "$releaseBase/download/v1.3.0/${name.replace(" ", "%20")}", size: Long = 1234) = buildJsonObject {
        put("name", name); put("browser_download_url", url); put("size", size)
    }
    private fun release(tag: String = "v1.3.0", url: String = "$releaseBase/tag/$tag", draft: Boolean = false,
        prerelease: Boolean = false, assets: List<JsonObject> = listOf(asset("Monica-KMP.msi"))) = UpdateHttpResponse(200, buildJsonObject {
        put("tag_name", tag); put("html_url", url); put("draft", draft); put("prerelease", prerelease)
        put("assets", JsonArray(assets)); put("body", "Synthetic release")
    }.toString().encodeToByteArray())

    private class FakeUpdateTransport(private val response: UpdateHttpResponse) : UpdateHttpTransport {
        lateinit var request: UpdateHttpRequest
        override suspend fun execute(request: UpdateHttpRequest): UpdateHttpResponse { this.request = request; return response }
    }
}
