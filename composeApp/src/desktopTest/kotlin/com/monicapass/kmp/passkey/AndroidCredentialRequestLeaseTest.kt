package com.monicapass.kmp.passkey

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.*

class AndroidCredentialRequestLeaseTest {
    private val caller = AndroidCallerIdentity.checked("com.example.app", listOf(byteArrayOf(1)), listOf(byteArrayOf(1)))
    private val site = PasskeySite("https://example.com", "example.com")
    private val request = """{"challenge":"AAECAwQFBgcICQoLDA0ODw","rpId":"example.com"}"""
    private fun lease(hash: ByteArray? = null, generation: () -> Long = { 7L }, clock: () -> Long = { 0L }) =
        AndroidCredentialRequestLease(caller, site, PasskeyOperationKind.ASSERT, request, hash, 7L, 1000, "record-1", generation, clock)
    private fun claim(lease: AndroidCredentialRequestLease, hash: ByteArray? = null) =
        lease.claim(caller, site, PasskeyOperationKind.ASSERT, request, hash, "record-1")

    @Test fun exactSystemRequestCanBeClaimedAndPublishedOnlyOnce() {
        val lease = lease()
        assertFalse(lease.publish { error("Published before claim") })
        assertTrue(claim(lease))
        assertFalse(claim(lease))
        var deliveries = 0
        assertTrue(lease.publish { deliveries++ })
        assertFalse(lease.publish { deliveries++ })
        assertEquals(1, deliveries)
        assertFalse(lease.isCurrent())
    }

    @Test fun anyChangedCallerSiteOptionsHashKindOrRecordIrrevocablyRevokes() {
        val other = AndroidCallerIdentity.checked("com.example.app", listOf(byteArrayOf(2)), listOf(byteArrayOf(2)))
        val checks: List<(AndroidCredentialRequestLease) -> Boolean> = listOf(
            { it.claim(other, site, PasskeyOperationKind.ASSERT, request, null, "record-1") },
            { it.claim(caller, site.copy(origin = "https://other.example.com"), PasskeyOperationKind.ASSERT, request, null, "record-1") },
            { it.claim(caller, site, PasskeyOperationKind.CREATE, request, null, "record-1") },
            { it.claim(caller, site, PasskeyOperationKind.ASSERT, request.replace("AAECAwQFBgcICQoLDA0ODw", "AQECAwQFBgcICQoLDA0ODw"), null, "record-1") },
            { it.claim(caller, site, PasskeyOperationKind.ASSERT, request, ByteArray(32), "record-1") },
            { it.claim(caller, site, PasskeyOperationKind.ASSERT, request, null, "record-2") },
            { it.claim(caller, site, PasskeyOperationKind.ASSERT, "", null, "record-1") })
        for (check in checks) {
            val lease = lease()
            assertFalse(check(lease)); assertFalse(claim(lease)); assertFalse(lease.isCurrent())
        }
    }

    @Test fun suppliedHashIsCopiedAndMustStillMatchSystemOption() {
        val original = ByteArray(32) { 3 }; val preserved = original.copyOf()
        val lease = lease(original); original.fill(4)
        assertTrue(claim(lease, preserved))
        assertTrue(lease.publish { })
        assertContentEquals(ByteArray(32) { 3 }, preserved)
        assertFails { lease(ByteArray(31)) }
    }

    @Test fun sessionChangeTimeoutAndClockReversalCannotBeRevived() {
        var generation = 7L
        val locked = lease(generation = { generation }); assertTrue(claim(locked)); generation = 8L
        assertFalse(locked.publish { error("Late session publication") }); generation = 7L
        assertFalse(locked.isCurrent())
        var nanos = 0L
        val expired = lease(clock = { nanos }); nanos = 1_000_000_000L
        assertFalse(claim(expired)); nanos = 0L; assertFalse(expired.isCurrent())
        val reversed = lease(clock = { nanos }); nanos = -1L; assertFalse(reversed.isCurrent())
    }

    @Test fun cancellationBeforeClaimOrAfterProofSuppressesDelivery() {
        val offered = lease(); offered.cancel(); assertFalse(claim(offered))
        val proved = lease(); assertTrue(claim(proved)); proved.cancel()
        assertFalse(proved.publish { error("Cancelled operation delivered") })
    }

    @Test fun cancelledWorkerResultAndConcurrentDuplicateDeliveryHaveOneGate() {
        val lease = lease(); assertTrue(claim(lease))
        val prepared = CountDownLatch(1); val release = CountDownLatch(1); val deliveries = AtomicInteger()
        val worker = thread {
            prepared.countDown(); check(release.await(5, TimeUnit.SECONDS))
            lease.publish { deliveries.incrementAndGet() }
        }
        assertTrue(prepared.await(5, TimeUnit.SECONDS)); lease.cancel(); release.countDown(); worker.join(5000)
        assertFalse(worker.isAlive); assertEquals(0, deliveries.get())
        val duplicate = lease(); assertTrue(claim(duplicate))
        val start = CountDownLatch(1)
        val workers = List(8) { thread { check(start.await(5, TimeUnit.SECONDS)); duplicate.publish { deliveries.incrementAndGet() } } }
        start.countDown(); workers.forEach { it.join(5000); assertFalse(it.isAlive) }
        assertEquals(1, deliveries.get())
    }

    @Test fun tokensAreUniqueAndDiagnosticsOmitRequestData() {
        val leases = List(32) { lease() }
        assertEquals(32, leases.map { it.id }.toSet().size)
        assertEquals("AndroidCredentialRequestLease(<opaque>)", leases.first().toString())
        assertFails { AndroidCredentialRequestLease(caller, site.copy(rpId = "other.org"), PasskeyOperationKind.ASSERT, request, null, 7L, 1000, currentGeneration = { 7L }) }
    }
}
