package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.models.*
import okio.ByteString
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Adapted from Android KeePassNativeMutation and KeePassLosslessTransfer.
 * Compare every native property, including plaintext content and protection bits,
 * before touching timestamps or maintaining history. Random salts are not edits.
 */
internal class NativeKeePassHistoryPolicy(private val nowProvider: () -> Instant = Instant::now) {
    fun edit(entry: Entry, meta: Meta, binaryPool: Map<ByteString, BinaryData>, transform: (Entry) -> Entry): Entry {
        val transformed = transform(entry)
        if (equivalent(entry, transformed)) return entry
        val now = nowProvider()
        val originalTimes = entry.times
        val updatedTimes = (transformed.times ?: originalTimes ?: newTimes(now)).copy(
            lastAccessTime = now, lastModificationTime = now,
            usageCount = originalTimes?.usageCount?.let { if (it == Int.MAX_VALUE) it else it + 1 } ?: 1,
        )
        val maintained = (entry.history + entry.copy(history = emptyList()))
            .filter { snapshot ->
                snapshot.times?.lastModificationTime?.let {
                    ChronoUnit.DAYS.between(it, now) < meta.maintenanceHistoryDays.toLong()
                } != false
            }
        return transformed.copy(times = updatedTimes, history = trimHistory(maintained, meta, binaryPool))
    }

    private fun trimHistory(history: List<Entry>, meta: Meta, binaryPool: Map<ByteString, BinaryData>): List<Entry> {
        if (history.isEmpty() || meta.historyMaxItems == 0 || meta.historyMaxSize == 0) return emptyList()
        val limit = meta.historyMaxItems.takeIf { it >= 0 } ?: history.size
        if (history.size <= limit && meta.historyMaxSize < 0) return history

        // Remove the oldest first (including undated entries), preserving native order for survivors.
        val oldestFirst by lazy {
            history.indices.sortedBy { history[it].times?.lastModificationTime ?: Instant.MIN }
        }
        val removed = BooleanArray(history.size)
        var count = (history.size - limit).coerceAtLeast(0)
        repeat(count) { removed[oldestFirst[it]] = true }
        if (meta.historyMaxSize >= 0) {
            val binarySizes = mutableMapOf<ByteString, Long>()
            val sizes = LongArray(history.size) { index ->
                if (removed[index]) 0L else estimateSize(history[index]) { hash ->
                    binarySizes.getOrPut(hash) { binaryPool[hash]?.rawContent?.size?.toLong() ?: 0L }
                }
            }
            var total = sizes.sum()
            while (total > meta.historyMaxSize) {
                val index = oldestFirst[count++]
                removed[index] = true
                total -= sizes[index]
            }
        }
        return if (count == 0) history else history.filterIndexed { index, _ -> !removed[index] }
    }

    fun accepts(history: List<Entry>, meta: Meta): Boolean {
        if (meta.historyMaxItems >= 0 && history.size > meta.historyMaxItems) return false
        val now = nowProvider()
        var total = 0L
        return history.all { version ->
            val time = version.times?.lastModificationTime ?: return@all false
            total += estimateSize(version) { 0L }
            ChronoUnit.DAYS.between(time, now) < meta.maintenanceHistoryDays.toLong() &&
                (meta.historyMaxSize < 0 || total <= meta.historyMaxSize)
        }
    }

    private fun estimateSize(entry: Entry, binarySize: (ByteString) -> Long): Long {
        var size = 128L
        entry.fields.forEach { (name, value) -> size += length(name) + length(value.content) }
        entry.binaries.forEach { size += length(it.name) + binarySize(it.hash) }
        entry.autoType?.let { autoType ->
            size += length(autoType.defaultSequence.orEmpty())
            autoType.items.forEach { size += length(it.window) + length(it.keystrokeSequence) }
        }
        size += length(entry.overrideUrl.orEmpty()) + length(entry.foregroundColor.orEmpty()) + length(entry.backgroundColor.orEmpty())
        entry.tags.forEach { size += length(it) }
        entry.customData.forEach { (key, value) -> size += length(key) + length(value.value) }
        return size
    }
    private fun length(value: String) = value.toByteArray(StandardCharsets.UTF_8).size.toLong()
    private fun newTimes(now: Instant) = TimeData(creationTime = now, lastAccessTime = now,
        lastModificationTime = now, locationChanged = now, expiryTime = now, expires = false, usageCount = 0)

    companion object {
        fun equivalent(expected: Entry, actual: Entry): Boolean =
            expected.uuid == actual.uuid && expected.icon == actual.icon && expected.customIconUuid == actual.customIconUuid &&
                expected.foregroundColor == actual.foregroundColor && expected.backgroundColor == actual.backgroundColor &&
                expected.overrideUrl == actual.overrideUrl && expected.times == actual.times && expected.autoType == actual.autoType &&
                fields(expected) == fields(actual) && expected.tags == actual.tags && expected.binaries == actual.binaries &&
                expected.history.size == actual.history.size && expected.history.zip(actual.history).all { (a, b) -> equivalent(a, b) } &&
                expected.customData == actual.customData && expected.previousParentGroup == actual.previousParentGroup &&
                expected.qualityCheck == actual.qualityCheck
        private fun fields(entry: Entry) = entry.fields.map { (name, value) ->
            Triple(name, value is EntryValue.Encrypted, value.content)
        }.sortedBy { it.first }
    }
}
