package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.database.KeePassDatabase
import app.keemobile.kotpass.database.modifiers.binaries
import app.keemobile.kotpass.models.*
import com.google.re2j.Pattern
import com.monicapass.kmp.platform.decodeImageBitmap
import java.nio.ByteBuffer
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import okio.ByteString

internal actual fun filterKeePassEntries(entries: List<NativeKeePassEntry>, filter: KeePassFilter): List<NativeKeePassEntry>? {
    val pattern = if (filter.regex) {
        if (filter.query.length > 2048) return null
        try { Pattern.compile(filter.query, Pattern.CASE_INSENSITIVE) } catch (_: IllegalArgumentException) { return null }
        catch (_: com.google.re2j.PatternSyntaxException) { return null }
    } else null
    val now = System.currentTimeMillis()
    fun matches(value: String) = pattern?.matcher(value)?.find() ?: value.contains(filter.query, true)
    return entries.filter { item ->
        if (!item.searchable || item.recycled) return@filter false
        val expiry = item.expiresAt
        val eligible = when (filter.expiry) {
            KeePassExpiry.ALL -> true
            KeePassExpiry.EXPIRED -> expiry != null && expiry <= now
            KeePassExpiry.ACTIVE -> expiry == null || expiry > now
            KeePassExpiry.NEVER -> expiry == null
        }
        fun tagged(tag: String) = item.tags.any { it.equals(tag, true) }
        eligible && (filter.tags.isEmpty() || if (filter.allTags) filter.tags.all(::tagged) else filter.tags.any(::tagged)) &&
            when (filter.field) {
                KeePassFieldFilter.ALL -> matches(item.title) || matches(item.userName) || matches(item.url)
                KeePassFieldFilter.TITLE -> matches(item.title)
                KeePassFieldFilter.USERNAME -> matches(item.userName)
                KeePassFieldFilter.URL -> matches(item.url)
            }
    }
}

internal fun KeePassDatabase.inspectTools(): KeePassInspection {
    val icons = content.meta.customIcons.keys.associate { it.toString() to 0 }.toMutableMap()
    val counts = mutableMapOf<ByteString, Int>()
    val names = mutableMapOf<ByteString, String>()
    fun count(id: UUID?) {
        val key = id?.toString() ?: return
        icons[key]?.let { icons[key] = it + 1 }
    }
    fun visitEntry(entry: Entry) {
        count(entry.customIconUuid)
        for (ref in entry.binaries) {
            counts[ref.hash] = (counts[ref.hash] ?: 0) + 1
            names.putIfAbsent(ref.hash, ref.name)
        }
        entry.history.forEach(::visitEntry)
    }
    fun visit(group: Group) {
        count(group.customIconUuid)
        group.entries.forEach(::visitEntry)
        group.groups.forEach(::visit)
    }
    visit(content.group)
    val valid = try {
        KdbxDatabaseCompare.validateDependencies(this)
        true
    } catch (_: IllegalArgumentException) { false }
    return KeePassInspection(valid, icons, binaries.map { (hash, value) ->
        KeePassBinaryUsage(names[hash] ?: hash.hex().take(12), value.rawContent.size.toLong(), counts[hash] ?: 0)
    }.sortedByDescending { it.bytes })
}

internal fun ByteArray.boundedPng(): Boolean {
    if (size !in 33..MAX_KEEPASS_ICON_BYTES) return false
    val header = ByteBuffer.wrap(this)
    return header.long == 0x89504e470d0a1a0aUL.toLong() && header.int == 13 && header.int == 0x49484452 &&
        header.int in 1..512 && header.int in 1..512
}

internal fun KeePassDatabase.changeIcons(change: KeePassChange): Meta {
    val icons = content.meta.customIcons.toMutableMap()
    when (change) {
        is KeePassChange.Icon -> {
            val bytes = change.png.copyOf()
            if (!bytes.boundedPng() || decodeImageBitmap(bytes) == null) failure(KeePassFailureCode.INVALID_OPERATION)
            val id = change.id?.let(UUID::fromString) ?: UUID.randomUUID()
            if (change.id != null && id !in icons) failure(KeePassFailureCode.NOT_FOUND)
            val named = header.version.isAtLeast(4, 1)
            val name = if (named) icons[id]?.name ?: change.name.take(255) else null
            icons[id] = CustomIcon(bytes, name, if (named) Instant.now().truncatedTo(ChronoUnit.SECONDS) else null)
        }
        is KeePassChange.RemoveIcons -> {
            val report = inspectTools()
            if (!report.valid || change.ids.any { report.iconReferences[it] != 0 }) failure(KeePassFailureCode.INVALID_OPERATION)
            change.ids.forEach { icons.remove(UUID.fromString(it)) }
        }
        else -> failure(KeePassFailureCode.INVALID_OPERATION)
    }
    return content.meta.copy(customIcons = icons)
}

internal fun NativeKeePassFieldProjection.transfer(db: KeePassDatabase, change: KeePassChange.Transfer): Group {
    val target = activeGroup(UUID.fromString(change.destination))
    val groups = change.groups.map { activeGroup(UUID.fromString(it)) }
    val entries = change.entries.map { entry(UUID.fromString(it)) }
    val selected = groups.mapTo(hashSetOf()) { it.uuid }
    fun insideSelection(id: UUID): Boolean {
        var cursor: UUID? = id
        while (cursor != null) {
            if (cursor in selected) return true
            cursor = parentOf(cursor)?.uuid
        }
        return false
    }
    if (insideSelection(target.uuid) || groups.any { insideSelection(parentOf(it.uuid)?.uuid ?: failure(KeePassFailureCode.INVALID_OPERATION)) } ||
        entries.any { (owner, _) -> isRecycled(owner) || insideSelection(owner.uuid) }) failure(KeePassFailureCode.INVALID_OPERATION)
    val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    fun moved(time: TimeData?) = (time ?: TimeData.create()).copy(locationChanged = now)
    fun duplicate(entry: Entry, id: UUID = UUID.randomUUID()): Entry {
        if (entry.fields.keys.any { it.contains("passkey", true) || it.contains("fido", true) } ||
            entry.customData.keys.any { it.contains("passkey", true) || it.contains("fido", true) } ||
            entry.fields["MonicaItemType"]?.content?.trim()?.uppercase() in setOf("PASSKEY", "STEAM_MAFILE")) failure(KeePassFailureCode.INVALID_OPERATION)
        return entry.copy(uuid = id, history = entry.history.map { duplicate(it, id) }, previousParentGroup = null)
    }
    fun duplicateGroup(group: Group): Group = group.copy(uuid = UUID.randomUUID(), previousParentGroup = null,
        groups = group.groups.map(::duplicateGroup), entries = group.entries.map { duplicate(it) })
    val previous = db.header.version.isAtLeast(4, 1)
    val incomingGroups = groups.mapNotNull { group ->
        val parent = checkNotNull(parentOf(group.uuid)).uuid
        when {
            change.copy -> duplicateGroup(group)
            parent == target.uuid -> null
            else -> group.copy(times = moved(group.times), previousParentGroup = if (previous) parent else group.previousParentGroup)
        }
    }
    val incomingEntries = entries.mapNotNull { (owner, entry) ->
        when {
            change.copy -> duplicate(entry)
            owner.uuid == target.uuid -> null
            else -> entry.copy(times = moved(entry.times), previousParentGroup = if (previous) owner.uuid else entry.previousParentGroup)
        }
    }
    val removedGroups = incomingGroups.mapTo(hashSetOf()) { it.uuid }
    val removedEntries = incomingEntries.mapTo(hashSetOf()) { it.uuid }
    fun rewrite(group: Group): Group {
        val children = group.groups.filterNot { it.uuid in removedGroups }.map(::rewrite)
        val remaining = group.entries.filterNot { it.uuid in removedEntries }
        return if (group.uuid == target.uuid) group.copy(groups = children + incomingGroups, entries = remaining + incomingEntries)
        else group.copy(groups = children, entries = remaining)
    }
    return rewrite(db.content.group)
}
