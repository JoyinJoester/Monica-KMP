package com.monicapass.kmp.passkey

import kotlin.test.*

class PasskeySitePolicyTest {
    @Test fun canonicalHostAndSubdomainOriginsMatchActualRpScope() {
        assertEquals(PasskeySite("https://login.example.com", "example.com"), PasskeySitePolicy.validateWebOrigin("https://LOGIN.Example.com:443/", "example.com"))
        assertEquals("https://example.com:8443", PasskeySitePolicy.validateWebOrigin("https://example.com:8443", "example.com").origin)
        for (origin in listOf("https://example.com.evil.org", "https://evil-example.com", "https://other.org")) {
            assertFails { PasskeySitePolicy.validateWebOrigin(origin, "example.com") }
        }
    }

    @Test fun publicAndPrivateSuffixesDoNotLetOneSiteClaimAnotherTenant() {
        for ((origin, rp) in listOf("https://example.com" to "com", "https://bank.co.uk" to "co.uk", "https://alice.github.io" to "github.io", "https://alice.blogspot.com" to "blogspot.com")) {
            assertFails { PasskeySitePolicy.validateWebOrigin(origin, rp) }
        }
        assertEquals("alice.github.io", PasskeySitePolicy.validateWebOrigin("https://alice.github.io", "alice.github.io").rpId)
        assertFails { PasskeySitePolicy.validateWebOrigin("https://bob.github.io", "alice.github.io") }
    }

    @Test fun onlyPureHttpsOriginsAreAcceptedFromTrustedAdapter() {
        for (origin in listOf("http://example.com", "https://user@example.com", "https://example.com/path", "https://example.com?q=x", "https://example.com#x", "https://example.com\\evil", "https://ex%61mple.com", "https://example.com:0", " https://example.com", "android:apk-key-hash:fake")) {
            assertFails { PasskeySitePolicy.validateWebOrigin(origin, "example.com") }
        }
        for (rp in listOf("127.0.0.1", "[::1]", "example.com.", "example..com", "https://example.com")) {
            assertFails { PasskeySitePolicy.validateWebOrigin("https://example.com", rp) }
        }
    }

    @Test fun idnIsCanonicalizedButLookalikeDomainsRemainDifferent() {
        val site = PasskeySitePolicy.validateWebOrigin("https://bücher.de", "bücher.de")
        assertEquals("https://xn--bcher-kva.de", site.origin)
        assertEquals("xn--bcher-kva.de", site.rpId)
        assertFails { PasskeySitePolicy.validateWebOrigin("https://exаmple.com", "example.com") } // Cyrillic a.
    }

    @Test fun localhostDevelopmentRequiresExplicitAdapterPolicy() {
        assertFails { PasskeySitePolicy.validateWebOrigin("http://localhost:5186", "localhost") }
        assertEquals(PasskeySite("http://localhost:5186", "localhost"), PasskeySitePolicy.validateWebOrigin("http://localhost:5186", "localhost", true))
        assertFails { PasskeySitePolicy.validateWebOrigin("http://localhost.evil.com", "localhost", true) }
        assertFails { PasskeySitePolicy.validateWebOrigin("http://example.com", "example.com", true) }
    }
}
