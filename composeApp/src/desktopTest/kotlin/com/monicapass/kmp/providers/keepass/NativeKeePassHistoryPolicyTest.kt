package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.models.*
import java.time.Instant
import java.util.UUID
import kotlin.test.*

class NativeKeePassHistoryPolicyTest {
    private val now = Instant.parse("2026-11-23T12:00:00Z")
    private val policy = NativeKeePassHistoryPolicy { now }
    private val unlimited = Meta(maintenanceHistoryDays = UInt.MAX_VALUE, historyMaxItems = -1, historyMaxSize = -1)
    private fun entry(time: Instant? = now, title: String = "Synthetic") = Entry(UUID.randomUUID(),
        fields = EntryFields(mapOf("Title" to EntryValue.Plain(title))),
        times = time?.let { TimeData.create().copy(lastModificationTime = it) })

    @Test fun loginHistoryRejectsTruncationAndSnapshotsWithOtherChanges() {
        val base = entry().copy(fields = EntryFields(mapOf("Password" to EntryValue.Encrypted(EncryptedValue.fromString("current")))))
        val row = com.monicapass.kmp.domain.VaultPasswordHistoryEntry("", "synthetic", now.toEpochMilli() - 5)
        val versions = base.loginHistory(listOf(row))
        assertTrue(policy.accepts(versions, unlimited))
        assertFalse(policy.accepts(versions, unlimited.copy(historyMaxItems = 0)))
        assertFalse(policy.accepts(versions, unlimited.copy(historyMaxSize = 1)))
        val version = versions.single()
        assertTrue(version.fields[TRANSFER_MILLIS] is EntryValue.Encrypted)
        assertTrue(version.fields["Password"] is EntryValue.Encrypted)
        val previous = version.copy(fields = EntryFields(version.fields.toMap() + ("UserName" to EntryValue.Plain("previous"))))
        assertNull(base.copy(history = listOf(previous)).loginAssets(emptyMap()).history)
        assertNull(base.copy(history = listOf(version.copy(tags = listOf("old")))).loginAssets(emptyMap()).history)
    }

    @Test fun fullNativeEqualityIgnoresSaltsAndFieldOrderButRetainsProtectionAndMetadata() {
        val original = entry().copy(fields = EntryFields(linkedMapOf("Title" to EntryValue.Plain("Synthetic"),
            "Plugin" to EntryValue.Encrypted(EncryptedValue.fromString(" \t retained \r\n")))))
        val rebuilt = original.copy(fields = EntryFields(linkedMapOf(
            "Plugin" to EntryValue.Encrypted(EncryptedValue.fromString(" \t retained \r\n")), "Title" to EntryValue.Plain("Synthetic"))))
        assertSame(original, policy.edit(original, unlimited, emptyMap()) { rebuilt })
        val variations = listOf(
            original.copy(fields = EntryFields(original.fields.toMap() + ("Plugin" to EntryValue.Plain(" \t retained \r\n")))),
            original.copy(qualityCheck = !original.qualityCheck), original.copy(previousParentGroup = UUID.randomUUID()),
            original.copy(customData = mapOf("plugin" to CustomDataValue("new", null))),
            original.copy(autoType = AutoTypeData(enabled = true)), original.copy(tags = listOf("different")),
            original.copy(foregroundColor = "#112233"), original.copy(overrideUrl = "cmd://synthetic"),
            original.copy(customIconUuid = UUID.randomUUID()), original.copy(backgroundColor = "#AABBCC"))
        variations.forEach { changed ->
            val result = policy.edit(original, unlimited, emptyMap()) { changed }
            assertEquals(1, result.history.size)
            assertEquals(now, result.times?.lastAccessTime)
            assertEquals(now, result.times?.lastModificationTime)
        }
    }

    @Test fun maintenanceDaysPreserveUnknownDatesAndItemLimitRemovesOldestModification() {
        val current = entry().copy(history = listOf(entry(now.minusSeconds(3 * 86400), "old"), entry(null, "unknown"), entry(now.minusSeconds(86400), "recent")))
        val aged = policy.edit(current, unlimited.copy(maintenanceHistoryDays = 2u), emptyMap()) { it.copy(tags = listOf("edit")) }
        assertEquals(listOf("unknown", "recent", "Synthetic"), aged.history.map { it.fields["Title"]?.content })
        val limited = policy.edit(current, unlimited.copy(historyMaxItems = 2), emptyMap()) { it.copy(tags = listOf("edit")) }
        assertEquals(listOf("recent", "Synthetic"), limited.history.map { it.fields["Title"]?.content })
        val zero = policy.edit(current, unlimited.copy(historyMaxItems = 0), emptyMap()) { it.copy(tags = listOf("edit")) }
        assertTrue(zero.history.isEmpty())
        assertSame(current, policy.edit(current, unlimited.copy(historyMaxItems = 0), emptyMap()) { it })
    }

    @Test fun sizeLimitIncludesAttachmentContentAndNativeStringsWithExactThreshold() {
        val binary = BinaryData.Uncompressed(true, ByteArray(1024) { 1 })
        val original = entry().copy(fields = EntryFields(mapOf("Title" to EntryValue.Plain("密"))),
            binaries = listOf(BinaryReference(binary.hash, "a.bin")), overrideUrl = "url", foregroundColor = "#123456",
            backgroundColor = "#654321", tags = listOf("tag"), customData = mapOf("key" to CustomDataValue("val", null)),
            autoType = AutoTypeData(enabled = true, defaultSequence = "seq"))
        val exact = 128 + 5 + 3 + 5 + 1024 + 3 + 7 + 7 + 3 + 3 + 3 + 3
        val pool = mapOf(binary.hash to binary)
        assertEquals(1, policy.edit(original, unlimited.copy(historyMaxSize = exact), pool) { it.copy(tags = listOf("new")) }.history.size)
        assertTrue(policy.edit(original, unlimited.copy(historyMaxSize = exact - 1), pool) { it.copy(tags = listOf("new")) }.history.isEmpty())
    }

    @Test fun usageCountSaturatesAndPriorHistoryIsFlat() {
        val original = entry().copy(times = entry().times!!.copy(usageCount = Int.MAX_VALUE), history = listOf(entry(title = "older")))
        val edited = policy.edit(original, unlimited, emptyMap()) { it.copy(tags = listOf("edit")) }
        assertEquals(Int.MAX_VALUE, edited.times?.usageCount)
        assertTrue(edited.history.all { it.history.isEmpty() })
    }

    @Test fun displaySortingRetainsOriginalIndexAndPlacesUnknownTimesLast() {
        val versions = listOf(NativeKeePassHistoryVersion(0, "late", 20, 4), NativeKeePassHistoryVersion(1, "unknown", null, 4),
            NativeKeePassHistoryVersion(2, "early", 10, 4), NativeKeePassHistoryVersion(3, "tied", 20, 4))
        assertEquals(listOf(3, 0, 2, 1), versions.newestFirst().map { it.index })
        assertEquals(listOf(0, 1, 2, 3), versions.map { it.index })
    }

    @Test fun combinedLimitsRemoveUndatedAndOldestTiesWithoutReorderingSurvivors() {
        val versions = listOf(entry(now, "A"), entry(null, "B"), entry(now.minusSeconds(1), "C"), entry(now, "D"))
        val current = entry(now, "E").copy(history = versions)
        val limited = unlimited.copy(historyMaxItems = 4, historyMaxSize = 2 * (128 + 5 + 1))
        val edited = policy.edit(current, limited, emptyMap()) { it.copy(tags = listOf("edit")) }
        assertEquals(listOf("D", "E"), edited.history.map { it.fields["Title"]?.content })
    }
}
