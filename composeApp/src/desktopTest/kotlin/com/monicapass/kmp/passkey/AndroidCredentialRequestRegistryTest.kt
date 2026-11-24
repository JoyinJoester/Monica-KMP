package com.monicapass.kmp.passkey

import kotlin.test.*

class AndroidCredentialRequestRegistryTest {
    private val caller = AndroidCallerIdentity.checked("com.example.app", listOf(byteArrayOf(1)), listOf(byteArrayOf(1)))
    private val site = PasskeySite("https://example.com", "example.com")
    private val request = """{"challenge":"AAECAwQFBgcICQoLDA0ODw","rpId":"example.com"}"""
    private fun lease(generation: () -> Long = { 1 }) = AndroidCredentialRequestLease(caller, site,
        PasskeyOperationKind.ASSERT, request, null, 1, 1000, "record", generation)

    @Test fun processRestartAndUnknownIdsCannotRecoverPendingRequest() {
        val registry = AndroidCredentialRequestRegistry(); val lease = lease()
        registry.offer("query", lease)
        assertSame(lease, registry.find(lease.id))
        assertNull(registry.find("unknown"))
        assertNull(AndroidCredentialRequestRegistry().find(lease.id))
    }

    @Test fun cancellationTargetsExactOwnerAndClearRevokesClaimedRequests() {
        val registry = AndroidCredentialRequestRegistry(); val one = lease(); val two = lease()
        registry.offer("one", one); registry.offer("two", two)
        registry.cancelOwner("one")
        assertNull(registry.find(one.id)); assertSame(two, registry.find(two.id))
        assertTrue(two.claim(caller, site, PasskeyOperationKind.ASSERT, request, null, "record"))
        registry.cancelAll()
        assertNull(registry.find(two.id)); assertFalse(two.publish { error("Clear allowed late response") })
    }

    @Test fun boundedCapacityReclaimsExpiredSessionWithoutEvictingCurrentRequest() {
        val registry = AndroidCredentialRequestRegistry(1); var generation = 1L
        val old = lease { generation }; val next = lease()
        registry.offer("old", old)
        assertFails { registry.offer("next", next) }
        assertSame(old, registry.find(old.id))
        generation = 2L; registry.offer("next", next)
        assertNull(registry.find(old.id)); assertSame(next, registry.find(next.id))
        assertFalse(registry.hasOwner("old")); assertTrue(registry.hasOwner("next"))
        registry.remove(next.id); assertFalse(next.isCurrent())
    }

    @Test fun exactOptionsCanBeSelectedWithoutCancellingOnOtherSystemOptions() {
        val lease = lease()
        assertFalse(lease.matchesOption(request.replace("example.com", "other.org"), null))
        assertTrue(lease.isCurrent()); assertTrue(lease.matchesOption(request, null))
        assertTrue(lease.claim(caller, site, PasskeyOperationKind.ASSERT, request, null, "record"))
        assertFalse(lease.claim(caller, site, PasskeyOperationKind.ASSERT, request, null, "record"))
    }
}
