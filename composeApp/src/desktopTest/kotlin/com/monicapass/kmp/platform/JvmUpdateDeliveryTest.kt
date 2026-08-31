package com.monicapass.kmp.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class JvmUpdateDeliveryTest {
    @Test
    fun comparesAndroidStyleVersionTags() {
        assertTrue(compareReleaseVersions("v1.2.10", "1.2.9") > 0)
        assertEquals(0, compareReleaseVersions("release-1.2", "v1.2.0"))
        assertTrue(compareReleaseVersions("stable", "nightly") > 0)
    }

    @Test
    fun parsesLatestReleaseAndSelectsApkAsset() = runTest {
        val transport = FakeUpdateTransport(
            UpdateHttpResponse(
                statusCode = 200,
                body = """
                    {"tag_name":"v1.3.0","html_url":"https://github.com/Monica-Pass/Monica/releases/tag/v1.3.0","name":"Monica 1.3","body":"Fixes","assets":[{"name":"Monica-KMP.zip","browser_download_url":"https://github.com/a.zip","content_type":"application/zip"},{"name":"Monica.apk","browser_download_url":"https://github.com/a.apk","content_type":"application/vnd.android.package-archive"}]}
                """.trimIndent().encodeToByteArray(),
            ),
        )
        val result = JvmUpdateDelivery(transport).checkLatestRelease("1.2.0").getOrThrow()
        assertTrue(result.isUpdateAvailable)
        assertEquals("v1.3.0", result.latestVersion)
        assertEquals("Monica.apk", result.apkAssetName)
        assertEquals("https://github.com/a.apk", result.apkDownloadUrl)
        assertEquals("GET", transport.request.method)
    }

    @Test
    fun rejectsNonSuccessfulOrUnsafeReleaseResponses() = runTest {
        val failed = JvmUpdateDelivery(FakeUpdateTransport(UpdateHttpResponse(503))).checkLatestRelease("1.0.0")
        assertTrue(failed.isFailure)

        val unsafe = JvmUpdateDelivery(FakeUpdateTransport(UpdateHttpResponse(200, "{}".encodeToByteArray())))
            .checkLatestRelease("1.0.0")
        assertTrue(unsafe.isFailure)
        assertFalse(unsafe.isSuccess)
    }

    private class FakeUpdateTransport(
        private val response: UpdateHttpResponse,
    ) : UpdateHttpTransport {
        lateinit var request: UpdateHttpRequest

        override suspend fun execute(request: UpdateHttpRequest): UpdateHttpResponse {
            this.request = request
            return response
        }
    }
}
