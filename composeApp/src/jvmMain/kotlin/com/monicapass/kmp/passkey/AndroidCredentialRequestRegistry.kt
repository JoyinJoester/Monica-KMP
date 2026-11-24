package com.monicapass.kmp.passkey

/** No disk fallback: a process restart must reject a stale PendingIntent. */
internal class AndroidCredentialRequestRegistry(private val maximum: Int = 32) {
    private data class Owned(val owner: String, val lease: AndroidCredentialRequestLease)
    private val monitor = Any()
    private val requests = linkedMapOf<String, Owned>()
    init { require(maximum in 1..128) }

    fun offer(owner: String, lease: AndroidCredentialRequestLease) = synchronized(monitor) {
        require(owner.isNotBlank())
        requests.entries.removeAll { !it.value.lease.isCurrent() }
        require(requests.size < maximum && lease.isCurrent() && lease.id !in requests) { "Credential request capacity exceeded" }
        requests[lease.id] = Owned(owner, lease)
    }

    fun find(id: String): AndroidCredentialRequestLease? = synchronized(monitor) {
        requests[id]?.lease?.takeIf { it.isCurrent() }.also { if (it == null) requests.remove(id) }
    }

    fun remove(id: String) = synchronized(monitor) { requests.remove(id)?.lease?.cancel(); Unit }
    fun hasOwner(owner: String): Boolean = synchronized(monitor) {
        requests.entries.removeAll { !it.value.lease.isCurrent() }
        requests.values.any { it.owner == owner }
    }
    fun cancelOwner(owner: String) = synchronized(monitor) {
        requests.entries.removeAll { (_, owned) -> (owned.owner == owner).also { if (it) owned.lease.cancel() } }
    }
    fun cancelAll() = synchronized(monitor) { requests.values.forEach { it.lease.cancel() }; requests.clear() }
}
