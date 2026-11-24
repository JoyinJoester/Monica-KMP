package com.monicapass.kmp.passkey

import java.net.InetAddress
import java.security.MessageDigest
import kotlin.test.*

class AndroidCallerAssociationPolicyTest {
    private val certificate = byteArrayOf(1, 3, 5, 7)
    private fun identity(packageName: String = "com.example.app", cert: ByteArray = certificate) =
        AndroidCallerIdentity.checked(packageName, listOf(cert), listOf(cert.copyOf()))
    private fun links(caller: AndroidCallerIdentity, relation: String = "delegate_permission/common.get_login_creds",
                      namespace: String = "android_app", pkg: String = caller.packageName, fingerprint: String = caller.certificateSha256) =
        """[{"relation":["$relation"],"target":{"namespace":"$namespace","package_name":"$pkg","sha256_cert_fingerprints":["$fingerprint"]}}]""".toByteArray()
    private fun pins(caller: AndroidCallerIdentity, build: String = "release") =
        """{"apps":[{"type":"android","info":{"package_name":"${caller.packageName}","signatures":[{"build":"$build","cert_fingerprint_sha256":"${caller.certificateSha256}"}]}}]}"""

    @Test fun certificateIdentityUsesCurrentInstalledSignerAndIndependentDigest() {
        val caller = identity()
        val expected = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate))
        assertEquals("android:apk-key-hash:$expected", caller.nativeOrigin)
        assertFails { AndroidCallerIdentity.checked(caller.packageName, listOf(certificate), listOf(byteArrayOf(2))) }
        assertFails { AndroidCallerIdentity.checked(caller.packageName, listOf(certificate, byteArrayOf(2)), listOf(certificate, byteArrayOf(2))) }
        assertFails { AndroidCallerIdentity.checked(caller.packageName, emptyList(), emptyList()) }
        assertFails { AndroidCallerIdentity.checked("com.example/evil", listOf(certificate), listOf(certificate)) }
        // A single new current signer works, but old history cannot authorize it.
        assertNotEquals(caller.key, identity(cert = byteArrayOf(2)).key)
    }

    @Test fun nativeAssociationRequiresExactPackageCertificateNamespaceAndRelation() {
        val caller = identity()
        assertEquals(PasskeySite(caller.nativeOrigin, "example.com"), AndroidCallerAssociationPolicy.nativeApp(caller, "example.com", links(caller)))
        for (bad in listOf(links(caller, pkg = "com.example.other"), links(caller, fingerprint = identity(cert = byteArrayOf(2)).certificateSha256),
            links(caller, namespace = "web"), links(caller, relation = "delegate_permission/common.handle_all_urls"))) {
            assertFails { AndroidCallerAssociationPolicy.nativeApp(caller, "example.com", bad) }
        }
        assertFails { AndroidCallerAssociationPolicy.nativeApp(identity(cert = byteArrayOf(2)), "example.com", links(caller)) }
    }

    @Test fun browserRequiresReleasePinAndSeparatelyVerifiedHttpsOrigin() {
        val caller = identity("com.example.browser")
        assertEquals(PasskeySite("https://login.example.com", "example.com"), AndroidCallerAssociationPolicy.browser(caller, "https://login.example.com", "example.com", pins(caller)))
        for (origin in listOf(caller.nativeOrigin, "https://evil.org", "http://example.com", "https://example.com/path")) {
            assertFails { AndroidCallerAssociationPolicy.browser(caller, origin, "example.com", pins(caller)) }
        }
        assertFails { AndroidCallerAssociationPolicy.browser(caller, "https://example.com", "example.com", pins(caller, "userdebug")) }
        assertFails { AndroidCallerAssociationPolicy.browser(caller, "https://example.com", "example.com", pins(identity("com.other.browser"))) }
        assertFails { AndroidCallerAssociationPolicy.browser(caller, "https://example.com", "example.com", pins(identity(cert = byteArrayOf(2)))) }
    }

    @Test fun malformedTypesRecursiveIncludesAndOversizedStatementsCannotAuthorize() {
        val caller = identity()
        val valid = links(caller).decodeToString()
        val bad = listOf("{}", "[]", "[{\"include\":\"https://example.com/authorized.json\"}]",
            valid.replace("[\"delegate_permission/common.get_login_creds\"]", "\"delegate_permission/common.get_login_creds\""),
            valid.replace("\"android_app\"", "123"), valid.replace(caller.certificateSha256, "00"),
            "[" + List(129) { valid.removePrefix("[").removeSuffix("]") }.joinToString(",") + "]")
        for (value in bad) assertFails { AndroidCallerAssociationPolicy.nativeApp(caller, "example.com", value.toByteArray()) }
        assertFails { AndroidCallerAssociationPolicy.nativeApp(caller, "example.com", ByteArray(AndroidCallerAssociationPolicy.MAX_ASSET_LINK_BYTES + 1)) }
        assertFails { AndroidCallerAssociationPolicy.nativeApp(caller, "example.com", byteArrayOf(0xc3.toByte(), 0x28)) }
    }

    @Test fun exactRpEndpointRejectsSuffixIpUserinfoPathAndLocalhost() {
        assertEquals("https://example.com/.well-known/assetlinks.json", AndroidCallerAssociationPolicy.assetLinksUrl("example.com"))
        for (rp in listOf("com", "github.io", "127.0.0.1", "localhost", "example.com/path", "user@example.com", "example.com:8443")) {
            assertFails { AndroidCallerAssociationPolicy.assetLinksUrl(rp) }
        }
    }

    @Test fun privateDnsAnswersAndMixedResolutionAreNotPublicAddresses() {
        for (address in listOf("0.0.0.0", "127.0.0.1", "10.1.2.3", "172.16.1.2", "192.168.1.2", "169.254.1.1", "100.64.1.1", "198.18.0.1", "224.0.0.1", "::1", "fc00::1", "fe80::1")) {
            assertFalse(AndroidAssetLinks.isPublicAddress(InetAddress.getByName(address)), address)
        }
        assertTrue(AndroidAssetLinks.isPublicAddress(InetAddress.getByName("8.8.8.8")))
        assertTrue(AndroidAssetLinks.isPublicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun nativeRequestsCannotSupplyDelegatedHashOrBypassAssociation() {
        val caller = identity()
        val association = AndroidPasskeyAssociation.nativeApp(caller, "example.com", links(caller))
        assertFails { VerifiedPasskeyCaller.android(association, ByteArray(32)) { true } }
        assertFails { VerifiedPasskeyCaller("unproven", caller.nativeOrigin) { true }.siteFor("example.com") }
        assertEquals(association.site, VerifiedPasskeyCaller.android(association, null) { true }.siteFor("example.com"))
        assertFails { VerifiedPasskeyCaller.android(association, null) { true }.siteFor("other.org") }
    }
}
