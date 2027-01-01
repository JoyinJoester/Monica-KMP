package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.constants.GroupOverride
import app.keemobile.kotpass.constants.PredefinedIcon
import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.modifiers.binaries
import app.keemobile.kotpass.database.modifiers.modifyBinaries
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.providers.hasPasswordFavoriteFlag
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

actual fun createNativeKeePassSession(source: KeePassSource): NativeKeePassSession = JvmNativeKeePassSession(source)

class JvmNativeKeePassSession(private val source: KeePassSource) : NativeKeePassSession {
    private data class State(val db: KeePassDatabase, val bytes: ByteArray?, val revision: String, val reasons: Set<KeePassReadOnlyReason>) {
        val projection = NativeKeePassFieldProjection(db.content.group, db.content.meta.recycleBinUuid)
        // Share an existing UI snapshot without extending the lifetime of resolved fields.
        var workspace: WeakReference<NativeKeePassWorkspace>? = null

    }
    private val historyPolicy = NativeKeePassHistoryPolicy(::now)
    private val mutex = Mutex()
    private val generation = AtomicLong()
    private val activeOperations = AtomicLong()
    private val publication = Any()
    private val lifecycle = Any()
    // Outstanding comparisons may still need a remote snapshot, never the retired database tree.
    private val retiredSnapshots = mutableListOf<ByteArray>()
    @Volatile private var state: State? = null
    override fun lock() {
        val retired = synchronized(publication) {
            generation.incrementAndGet()
            state.also { state = null }
        }
        retire(retired)
    }

    override suspend fun open(credentials: KdbxCredentials): NativeKeePassWorkspace = initialize { guard ->
        val snapshot = source.read()
        guard()
        val compatibility = KeePassCompatibility(snapshot.bytes)
        val db = decode(snapshot.bytes, translate { credentials.toNative() }, compatibility)
        if (!source.writable) compatibility.reasons += KeePassReadOnlyReason.SOURCE_READ_ONLY
        State(db, if (source is JvmLocalKeePassSource) null else snapshot.bytes.copyOf(), snapshot.revision, compatibility.reasons.toSet())
    }
    override suspend fun updateSecurity(revision: String, current: KdbxCredentials, replacement: KdbxCredentials?,
        security: KeePassSecurity): NativeKeePassWorkspace = mutate(revision) { db ->
        if (source !is JvmLocalKeePassSource) failure(KeePassFailureCode.READ_ONLY)
        if (replacement?.password == "") failure(KeePassFailureCode.INVALID_CREDENTIALS)
        db.withSecurity(current.toNative(), replacement?.toNative(), security, now())
    }

    internal suspend fun compare(revision: String, name: String, other: KeePassSource,
        otherName: String, credentials: KdbxCredentials): NativeKeePassComparison = withContext(Dispatchers.IO) {
        beginOperation()
        try {
        val token = generation.get()
        val call = currentCoroutineContext()
        val guard = { checkGeneration(token) }
        val active = { call.ensureActive(); guard() }
        val left = mutex.withLock {
            val opened = state ?: failure(KeePassFailureCode.LOCKED)
            validateSource(opened, revision, active)
            if (opened.reasons.any { it != KeePassReadOnlyReason.SOURCE_READ_ONLY }) failure(KeePassFailureCode.READ_ONLY)
            opened
        }
        val snapshot = other.read()
        try {
            val rightRevision = snapshot.revision
            val rightHash = MessageDigest.getInstance("SHA-256").digest(snapshot.bytes)
            val leftDb = if (source is JvmLocalKeePassSource) {
                val local = source.read()
                try {
                    if (local.revision != revision) failure(KeePassFailureCode.CONFLICT)
                    translate { KdbxDatabaseCompare.decode(local.bytes, left.db.credentials, active) }
                } finally { local.bytes.fill(0) }
            } else translate { KdbxDatabaseCompare.decode(checkNotNull(left.bytes), left.db.credentials, active) }
            active()
            val rightDb = translate { KdbxDatabaseCompare.decode(snapshot.bytes, credentials.toNative(), active) }
            val validate: suspend () -> Unit = {
                guard()
                validateRevision(revision)
                val latest = other.read()
                try {
                    if (latest.revision != rightRevision || !rightHash.contentEquals(MessageDigest.getInstance("SHA-256").digest(latest.bytes)))
                        failure(KeePassFailureCode.CONFLICT)
                } finally { latest.bytes.fill(0) }
                guard()
            }
            validate()
            val sync: SyncWriter? = if (source is JvmLocalKeePassSource && other is JvmLocalKeePassSource &&
                left.reasons.isEmpty() && source.writable && other.writable && !source.sameFile(other) &&
                leftDb.content.group.uuid == rightDb.content.group.uuid) {
                { merged, peer, check -> synchronizeLocal(source, revision, other, rightRevision, merged, peer, check) }
            } else null
            KdbxDatabaseCompare.open(name, otherName, leftDb, rightDb, validate, guard, sync).also { active() }
        } finally { snapshot.bytes.fill(0) }
        } finally {
            endOperation()
        }
    }
    private suspend fun synchronizeLocal(local: JvmLocalKeePassSource, revision: String,
        other: JvmLocalKeePassSource, peerRevision: String, merged: KeePassDatabase, peer: KeePassDatabase,
        guard: () -> Unit): NativeKeePassWorkspace = mutex.withLock {
        guard()
        val current = state ?: failure(KeePassFailureCode.LOCKED)
        if (current.revision != revision || local.sameFile(other)) failure(KeePassFailureCode.CONFLICT)
        if (current.reasons.isNotEmpty() || !local.writable || !other.writable) failure(KeePassFailureCode.READ_ONLY)
        fun verify(db: KeePassDatabase, bytes: ByteArray): KeePassDatabase {
            guard()
            val reopened = translate { KdbxDatabaseCompare.decode(bytes, db.credentials, guard) }
            if (db.security() != reopened.security() || KdbxNativeFingerprint.database(db) != KdbxNativeFingerprint.database(reopened)) {
                failure(KeePassFailureCode.READ_ONLY)
            }
            return reopened
        }
        val bytes = encode(merged)
        try {
            val verified = verify(merged, bytes)
            val peerBytes = encode(peer)
            try {
                verify(peer, peerBytes)
                guard()
                local.validate(revision)
                other.validate(peerRevision)
                // Each file has its own conditional replace and encrypted recovery point.
                // Once the peer commits, never roll it back over another writer's changes.
                val savedPeer = other.writeRevision(peerRevision, peerBytes) {
                    guard()
                    local.validate(revision)
                }
                try {
                    guard()
                    other.validate(savedPeer)
                    val saved = local.writeRevision(revision, bytes) {
                        guard()
                        other.validate(savedPeer)
                    }
                    other.validate(savedPeer)
                    local.validate(saved)
                    val next = State(verified, null, saved, emptySet())
                    val workspace = snapshot(next)
                    synchronized(publication) {
                        guard()
                        state = next
                    }
                    workspace
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failure(KeePassFailureCode.WRITE_UNCERTAIN)
                }
            } finally { peerBytes.fill(0) }
        } finally { bytes.fill(0) }
    }

    override suspend fun create(name: String, credentials: KdbxCredentials): NativeKeePassWorkspace = initialize { guard ->
        if (!source.writable) failure(KeePassFailureCode.READ_ONLY)
        validateName(name)
        val db = translate { KeePassDatabase.Ver4x.create(name, Meta(generator = "Monica KMP", name = name), credentials.toNative()) }
        val encoded = encode(db)
        guard()
        val revision = source.create(encoded, guard)
        guard()
        State(decode(encoded, db.credentials, KeePassCompatibility(encoded)), if (source is JvmLocalKeePassSource) null else encoded, revision, emptySet())
    }
    private suspend fun initialize(block: suspend (() -> Unit) -> State): NativeKeePassWorkspace {
        beginOperation()
        try {
            val (token, retired) = synchronized(publication) {
                generation.incrementAndGet() to state.also { state = null }
            }
            retire(retired)
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    val context = currentCoroutineContext()
                    val guard = { context.ensureActive(); checkGeneration(token) }
                    guard()
                    // Source failures retain their adapter-specific type (e.g. TLS/auth/network).
                    // Only native credential/XML/crypto operations translate to KeePass failures.
                    val result = block(guard)
                    synchronized(publication) { guard(); state = result }
                    snapshot(result).also { guard() }
                }
            }
        } finally {
            endOperation()
        }
    }
    private fun checkGeneration(token: Long) { if (generation.get() != token) failure(KeePassFailureCode.LOCKED) }
    private fun beginOperation() {
        synchronized(lifecycle) { activeOperations.incrementAndGet() }
    }
    private fun endOperation() {
        val pending = synchronized(lifecycle) {
            if (activeOperations.decrementAndGet() != 0L || retiredSnapshots.isEmpty()) emptyList()
            else retiredSnapshots.toList().also { retiredSnapshots.clear() }
        }
        pending.forEach { it.fill(0) }
    }
    private fun retire(value: State?) {
        val bytes = value?.bytes ?: return
        val clearNow = synchronized(lifecycle) {
            if (activeOperations.get() == 0L) true else {
                retiredSnapshots += bytes
                false
            }
        }
        if (clearNow) bytes.fill(0)
    }
    private suspend fun <T> read(block: (State) -> T): T {
        beginOperation()
        val token = generation.get()
        try {
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    ensureActive(); checkGeneration(token)
                    val current = state ?: failure(KeePassFailureCode.LOCKED)
                    val result = translate { block(current) }
                    ensureActive(); checkGeneration(token)
                    result
                }
            }
        } finally {
            endOperation()
        }
    }
    private suspend fun mutate(expectedRevision: String? = null, block: NativeKeePassFieldProjection.(KeePassDatabase) -> KeePassDatabase): NativeKeePassWorkspace {
        beginOperation()
        val token = generation.get()
        try {
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    val context = currentCoroutineContext()
                    val guard = { context.ensureActive(); checkGeneration(token) }
                    guard()
                    val old = state ?: failure(KeePassFailureCode.LOCKED)
                    if (old.reasons.isNotEmpty() || !source.writable) failure(KeePassFailureCode.READ_ONLY)
                    if (expectedRevision != null) validateSource(old, expectedRevision, guard)
                    val next = translate { old.projection.block(old.db) }
                    guard()
                    if (next == old.db) return@withLock snapshot(old).also { guard() }
                    val bytes = encode(next)
                    guard()
                    // Decode before writing and compare all modeled native values, not portable entries.
                    val compatibility = KeePassCompatibility(bytes)
                    val verified = decode(bytes, next.credentials, compatibility)
                    guard()
                    if (compatibility.reasons.isNotEmpty() || next.security() != verified.security() || !sameNativeContent(next, verified)) {
                        synchronized(publication) { guard(); state = old.copy(reasons = old.reasons + KeePassReadOnlyReason.UNSUPPORTED_XML) }
                        failure(KeePassFailureCode.READ_ONLY)
                    }
                    guard()
                    val revision = try {
                        // The local revision includes the ciphertext digest. Stream the verified backup from disk.
                        if (source is JvmLocalKeePassSource) source.writeRevision(old.revision, bytes, guard)
                        else source.write(old.revision, checkNotNull(old.bytes).copyOf(), bytes.copyOf(), guard)
                    }
                    catch (error: KeePassProviderException) {
                        if (error.code in setOf(KeePassFailureCode.CONFLICT, KeePassFailureCode.WRITE_UNCERTAIN)) {
                            val retired = synchronized(publication) {
                                if (generation.get() == token) {
                                    generation.incrementAndGet()
                                    state.also { state = null }
                                } else null
                            }
                            retire(retired)
                        }
                        throw error
                    }
                    val result = State(verified, if (source is JvmLocalKeePassSource) null else bytes, revision, emptySet())
                    val retired = synchronized(publication) {
                        guard()
                        state.also { state = result }
                    }
                    if (retired !== result) retire(retired)
                    snapshot(result).also { guard() }
                }
            }
        } finally {
            endOperation()
        }
    }
    override suspend fun workspace() = read(::snapshot)
    override suspend fun validateRevision(expectedRevision: String) {
        beginOperation()
        try {
            val token = generation.get()
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    val guard = { ensureActive(); checkGeneration(token) }
                    guard()
                    validateSource(state ?: failure(KeePassFailureCode.LOCKED), expectedRevision, guard)
                    guard()
                }
            }
        } finally {
            endOperation()
        }
    }
    private suspend fun validateSource(current: State, expectedRevision: String, guard: () -> Unit) {
        if (current.revision != expectedRevision) failure(KeePassFailureCode.CONFLICT)
        if (source is JvmLocalKeePassSource) {
            source.validate(expectedRevision)
            guard()
            return
        }
        val observed = source.read()
        try {
            guard()
            if (observed.revision != current.revision || !observed.bytes.contentEquals(current.bytes))
                failure(KeePassFailureCode.CONFLICT)
        } finally { observed.bytes.fill(0) }
    }
    override suspend fun checkedEntry(id: String, expectedRevision: String): NativeKeePassEntryDetail {
        beginOperation()
        try {
            val token = generation.get()
            return withContext(Dispatchers.IO) {
                mutex.withLock {
                    ensureActive(); checkGeneration(token)
                    val current = state ?: failure(KeePassFailureCode.LOCKED)
                    val context = currentCoroutineContext()
                    val guard = { context.ensureActive(); checkGeneration(token) }
                    validateSource(current, expectedRevision, guard)
                    val (group, entry) = current.projection.entry(uuid(id))
                    if (current.projection.isRecycled(group)) failure(KeePassFailureCode.NOT_FOUND)
                    detail(current, group, entry).also { guard() }
                }
            }
        } finally {
            endOperation()
        }
    }
    override suspend fun entry(id: String, historyIndex: Int?) = read { current -> selectedDetail(current, id, historyIndex) }
    private fun selectedDetail(current: State, id: String, historyIndex: Int?): NativeKeePassEntryDetail {
        val (group, entry) = current.projection.entry(uuid(id))
        val result = detail(current, group, entry, historical(entry, historyIndex))
        return result.copy(entry = result.entry.copy(historyCount = entry.history.size,
            writable = historyIndex == null && result.entry.writable))
    }
    override suspend fun createGroup(parentId: String, name: String, notes: String) = mutate { db ->
        validateName(name)
        val parent = activeGroup(uuid(parentId))
        db.withRoot(changeGroup(db.content.group, parent.uuid) { it.copy(groups = it.groups + Group(UUID.randomUUID(), name, notes, times = times())) })
    }
    override suspend fun updateGroup(id: String, name: String, notes: String) = mutate { db ->
        validateName(name)
        db.withRoot(changeGroup(db.content.group, uuid(id)) { it.copy(name = name, notes = notes, times = touch(it.times)) })
    }
    override suspend fun updateGroupOptions(id: String, name: String, notes: String, options: NativeKeePassGroupOptions,
        revision: String) = mutate(revision) { db ->
        validateName(name); require(notes.length <= 1_000_000 && options.defaultSequence.orEmpty().length <= 65536)
        require(options.tags.none { it.isBlank() || it.length > 4096 || ',' in it || ';' in it })
        val original = activeGroup(uuid(id))
        require(db.header.version.isAtLeast(4, 1) || options.tags == original.tags)
        if (name == original.name && notes == original.notes && options == original.options()) return@mutate db
        val fresh = touch(original.times)
        val time = if (options.expires == (original.times?.expires ?: false) && options.expiryUtc == original.times?.expiryTime?.toString()) fresh else {
            val expiry = options.expiryUtc?.takeIf { it.isNotBlank() }?.let(Instant::parse)
            require(!options.expires || expiry != null)
            fresh.copy(expires = options.expires, expiryTime = expiry)
        }
        db.withRoot(changeGroup(db.content.group, uuid(id)) { it.copy(name = name, notes = notes, times = time,
            defaultAutoTypeSequence = options.defaultSequence, enableAutoType = options.autoType.native(),
            enableSearching = options.searching.native(), tags = options.tags) })
    }
    override suspend fun updateDatabaseOptions(options: NativeKeePassDatabaseOptions, revision: String) = mutate(revision) { db ->
        val old = db.content.meta
        require(options.name.length <= 4096 && options.defaultUser.length <= 65536 && options.description.length <= 1_000_000)
        require(options.historyMaxItems >= -1 && options.historyMaxBytes >= -1)
        if (old.options() == options) return@mutate db
        val changed = now()
        val meta = old.copy(name = options.name, description = options.description, defaultUser = options.defaultUser,
            nameChanged = if (old.name != options.name) changed else old.nameChanged,
            descriptionChanged = if (old.description != options.description) changed else old.descriptionChanged,
            defaultUserChanged = if (old.defaultUser != options.defaultUser) changed else old.defaultUserChanged,
            recycleBinEnabled = options.recycleBinEnabled,
            recycleBinChanged = if (old.recycleBinEnabled != options.recycleBinEnabled) changed else old.recycleBinChanged,
            historyMaxItems = options.historyMaxItems, historyMaxSize = options.historyMaxBytes,
            settingsChanged = if (db.header.version.isAtLeast(4, 0)) changed else old.settingsChanged)
        db.withContent(db.content.copy(meta = meta))
    }
    private fun GroupOverride.presentation() = when (this) {
        GroupOverride.Inherit -> NativeKeePassPolicy.INHERIT; GroupOverride.Enabled -> NativeKeePassPolicy.ENABLED
        GroupOverride.Disabled -> NativeKeePassPolicy.DISABLED
    }
    private fun NativeKeePassPolicy.native() = when (this) {
        NativeKeePassPolicy.INHERIT -> GroupOverride.Inherit; NativeKeePassPolicy.ENABLED -> GroupOverride.Enabled
        NativeKeePassPolicy.DISABLED -> GroupOverride.Disabled
    }
    private fun Group.options() = NativeKeePassGroupOptions(defaultAutoTypeSequence,
        enableAutoType.presentation(), enableSearching.presentation(), times?.expires ?: false, times?.expiryTime?.toString(), Collections.unmodifiableList(tags))
    private fun Meta.options() = NativeKeePassDatabaseOptions(name, description, defaultUser, historyMaxItems, historyMaxSize, recycleBinEnabled)

    override suspend fun moveGroup(id: String, parentId: String) = mutate { db -> moveGroup(db, uuid(id), uuid(parentId)) }
    override suspend fun createEntry(groupId: String, patch: NativeKeePassEntryPatch) = mutate(patch.expectedRevision) { db ->
        val target = uuid(groupId)
        activeGroup(target)
        val entry = applyPatch(Entry(UUID.randomUUID(), times = times()), patch, db.content.meta)
        db.withRoot(changeGroup(db.content.group, target) { it.copy(entries = it.entries + entry) })
    }
    override suspend fun acceptsLoginHistory(fields: List<NativeKeePassField>, history: List<VaultPasswordHistoryEntry>,
        revision: String) = read { current ->
        check(current.revision == revision)
        val meta = current.db.content.meta
        val base = applyPatch(Entry(UUID.randomUUID(), times = times()), NativeKeePassEntryPatch(fields), meta)
        historyPolicy.accepts(base.loginHistory(history), meta)
    }

    override suspend fun createLogin(groupId: String, fields: List<NativeKeePassField>, files: List<KeePassLoginFile>,
        history: List<VaultPasswordHistoryEntry>, revision: String) = mutate(revision) { db ->
        val target = uuid(groupId)
        activeGroup(target)
        val base = applyPatch(Entry(UUID.randomUUID(), times = times()), NativeKeePassEntryPatch(fields), db.content.meta)
        val versions = base.loginHistory(history)
        require(historyPolicy.accepts(versions, db.content.meta))
        require(files.size <= 128 && files.distinctBy { it.name }.size == files.size)
        require(files.sumOf { it.bytes.size.toLong() } <= MAX_NATIVE_BYTES)
        val pool = db.binaries.toMutableMap()
        val types = mutableMapOf<String, CustomDataValue>()
        val refs = files.map { file ->
            validateName(file.name)
            require(file.bytes.size in 1..MAX_ATTACHMENT_BYTES)
            val binary = BinaryData.Uncompressed(db is KeePassDatabase.Ver4x, file.bytes)
            pool.getOrPut(binary.hash) { binary }
            val ref = BinaryReference(binary.hash, file.name)
            if (file.mime != DEFAULT_LOGIN_MIME) {
                require(db is KeePassDatabase.Ver4x)
                types[ref.mimeKey()] = CustomDataValue(file.mime, null)
            }
            ref
        }
        val entry = base.copy(history = versions, binaries = refs, customData = types)
        db.modifyBinaries { pool }.withRoot(changeGroup(db.content.group, target) { it.copy(entries = it.entries + entry) })
    }

    override suspend fun loginAssets(id: String, revision: String) = read { current ->
        check(current.revision == revision)
        val (group, entry) = current.projection.entry(uuid(id))
        require(!current.projection.isRecycled(group))
        entry.loginAssets(current.db.binaries)
    }

    override suspend fun createEntryWithAttachment(groupId: String, patch: NativeKeePassEntryPatch,
        name: String, bytes: ByteArray, expectedRevision: String): NativeKeePassWorkspace {
        validateName(name)
        if (bytes.size !in 1..MAX_ATTACHMENT_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        val copy = bytes.copyOf()
        val capturedPatch = patch.copy(fields = patch.fields.toList(), removedFieldNames = patch.removedFieldNames.toSet(), tags = patch.tags?.toList())
        return try { mutate(expectedRevision) { db ->
            val target = uuid(groupId)
            activeGroup(target)
            // KDBX3 XML has no binary memory-protection bit; KDBX4 inner headers do.
            val binary = BinaryData.Uncompressed(db is KeePassDatabase.Ver4x, copy)
            val entry = applyPatch(Entry(UUID.randomUUID(), times = times()), capturedPatch, db.content.meta)
                .copy(binaries = listOf(BinaryReference(binary.hash, name)))
            db.modifyBinaries { it + (binary.hash to binary) }
                .withRoot(changeGroup(db.content.group, target) { it.copy(entries = it.entries + entry) })
        } } finally { copy.fill(0) }
    }
    override suspend fun checkedEntryWithAttachment(id: String, expectedRevision: String,
        name: String, maxBytes: Int): NativeKeePassAttachmentRead {
        if (maxBytes !in 1..MAX_ATTACHMENT_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        beginOperation()
        try {
            val token = generation.get()
            return withContext(Dispatchers.IO) { mutex.withLock {
                val context = currentCoroutineContext()
                val guard = { context.ensureActive(); checkGeneration(token) }
                guard()
                val current = state ?: failure(KeePassFailureCode.LOCKED)
                validateSource(current, expectedRevision, guard)
                val (group, entry) = current.projection.entry(uuid(id))
                if (current.projection.isRecycled(group)) failure(KeePassFailureCode.NOT_FOUND)
                val ref = entry.binaries.singleOrNull { it.name == name } ?: failure(KeePassFailureCode.NOT_FOUND)
                val binary = current.db.binaries[ref.hash] ?: failure(KeePassFailureCode.INVALID_FORMAT)
                val bytes = binary.readBounded(maxBytes)
                try {
                    if (bytes.size !in 1..maxBytes) failure(KeePassFailureCode.RESOURCE_LIMIT)
                    guard()
                    NativeKeePassAttachmentRead(detail(current, group, entry), bytes).also { guard() }
                } catch (error: Throwable) { bytes.fill(0); throw error }
            } }
        } finally {
            endOperation()
        }
    }
    override suspend fun replaceAttachment(id: String, name: String, expectedHash: String, bytes: ByteArray,
        expectedRevision: String): NativeKeePassWorkspace {
        validateName(name)
        if (bytes.size !in 1..MAX_ATTACHMENT_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        val copy = bytes.copyOf()
        return try { mutate(expectedRevision) { db ->
            val (group, original) = entry(uuid(id))
            activeGroup(group.uuid)
            val ref = original.binaries.singleOrNull { it.name == name } ?: failure(KeePassFailureCode.NOT_FOUND)
            if (ref.hash.hex() != expectedHash) failure(KeePassFailureCode.CONFLICT)
            val old = db.binaries[ref.hash] ?: failure(KeePassFailureCode.INVALID_FORMAT)
            // KDBX3 cannot persist a binary memory-protection bit. KDBX4 keeps the original bit.
            val binary = BinaryData.Uncompressed(db is KeePassDatabase.Ver4x && old.memoryProtection, copy)
            if (binary.hash == ref.hash) return@mutate db
            val updated = original.copy(binaries = original.binaries.map {
                if (it == ref) BinaryReference(binary.hash, name) else it
            })
            changeEntry(db.modifyBinaries { it + (binary.hash to binary) }, original.uuid) {
                editHistory(db, it, updated)
            }
        } } finally { copy.fill(0) }
    }
    override suspend fun updateEntry(id: String, patch: NativeKeePassEntryPatch) = mutate(patch.expectedRevision) { db ->
        changeEntry(db, uuid(id)) { entry -> editHistory(db, entry, applyPatch(entry, patch, db.content.meta)) }
    }
    override suspend fun moveEntry(id: String, groupId: String) = mutate { db -> moveEntry(db, uuid(id), uuid(groupId)) }
    override suspend fun retireLogins(ids: Set<String>, group: String, expectedRevision: String) = mutate(expectedRevision) { db ->
        fun linked(entry: Entry): Boolean = entry.fields.any { (_, field) -> field.content.contains("{REF:", true) } ||
            entry.history.any(::linked)
        fun references(node: Group): Boolean = node.entries.any(::linked) || node.groups.any(::references)
        if (ids.isEmpty() || references(db.content.group)) failure(KeePassFailureCode.INVALID_OPERATION)
        val parent = activeGroup(uuid(group))
        val selected = ids.map { id ->
            val (owner, item) = entry(uuid(id))
            if (owner.uuid != parent.uuid || item.fields.keys.any { it.contains("passkey", true) }) {
                failure(KeePassFailureCode.INVALID_OPERATION)
            }
            item
        }
        val selectedIds = selected.mapTo(HashSet()) { it.uuid }
        if (selectedIds.size != selected.size) failure(KeePassFailureCode.INVALID_OPERATION)
        val root = changeGroup(db.content.group, parent.uuid) { source ->
            source.copy(entries = source.entries.filterNot { it.uuid in selectedIds })
        }
        val moved = selected.map { it.movedFrom(parent.uuid, db) }
        appendToRecycle(db.withRoot(root)) { it.copy(entries = it.entries + moved) }
    }
    override suspend fun trashEntry(id: String) = mutate { db ->
        val (source, item) = entry(uuid(id))
        activeGroup(source.uuid)
        val root = removeEntry(db.content.group, source.uuid, item.uuid)
        appendToRecycle(db.withRoot(root)) { it.copy(entries = it.entries + item.movedFrom(source.uuid, db)) }
    }
    override suspend fun restoreEntry(id: String, groupId: String?) = mutate { db ->
        val (source, item) = entry(uuid(id))
        if (!isRecycled(source)) failure(KeePassFailureCode.INVALID_OPERATION)
        val target = groupId?.let(::uuid) ?: restoreTarget(item.previousParentGroup, db.content.group)
        moveEntry(db, item.uuid, target)
    }
    override suspend fun trashGroup(id: String) = mutate { db ->
        val source = activeGroup(uuid(id))
        val bin = db.content.meta.recycleBinUuid
        if (bin != null && isAncestor(source.uuid, bin)) failure(KeePassFailureCode.INVALID_OPERATION)
        val (root, moved) = detachGroup(db, source)
        appendToRecycle(db.withRoot(root)) { it.copy(groups = it.groups + moved) }
    }
    override suspend fun restoreGroup(id: String, parentId: String?) = mutate { db ->
        val source = group(uuid(id))
        if (!isRecycled(source)) failure(KeePassFailureCode.INVALID_OPERATION)
        val target = parentId?.let(::uuid) ?: restoreTarget(source.previousParentGroup, db.content.group)
        moveGroup(db, source.uuid, target)
    }
    override suspend fun restoreHistory(id: String, historyIndex: Int, expectedRevision: String) = mutate(expectedRevision) { db ->
        changeEntry(db, uuid(id)) { entry ->
            val previous = historical(entry, historyIndex)
            editHistory(db, entry, previous.copy(uuid = entry.uuid, history = entry.history))
        }
    }
    override suspend fun deleteHistory(id: String, historyIndex: Int, expectedRevision: String) = mutate(expectedRevision) { db ->
        changeEntry(db, uuid(id)) { entry ->
            historical(entry, historyIndex)
            entry.copy(history = entry.history.filterIndexed { index, _ -> index != historyIndex })
        }
    }
    override suspend fun historyPage(id: String, page: Int, expectedRevision: String) = read { current ->
        if (current.revision != expectedRevision) failure(KeePassFailureCode.CONFLICT)
        val (_, entry) = current.projection.entry(uuid(id))
        current.projection.historyPage(entry, page)
    }
    override suspend fun checkedHistoryEntry(id: String, historyIndex: Int?, expectedRevision: String): NativeKeePassEntryDetail {
        beginOperation()
        try {
            val token = generation.get()
            return withContext(Dispatchers.IO) { mutex.withLock {
                val context = currentCoroutineContext()
                val guard = { context.ensureActive(); checkGeneration(token) }
                guard()
                val current = state ?: failure(KeePassFailureCode.LOCKED)
                validateSource(current, expectedRevision, guard)
                val result = selectedDetail(current, id, historyIndex)
                guard()
                result
            } }
        } finally {
            endOperation()
        }
    }
    // Project only approved IDs. References must never pull a value from outside that set.
    private suspend fun <T> inspectLogins(revision: String, ids: Set<String>, report: Boolean,
        inspect: (Sequence<Pair<String, Entry>>) -> T): T {
        validateRevision(revision)
        return read { current ->
            if (current.revision != revision) failure(KeePassFailureCode.CONFLICT)
            val eligible = snapshot(current).entries.filter { item ->
                item.id in ids && !item.recycled && item.plainLoginTitle &&
                    (if (report) item.reportEligible else item.fillEligible)
            }
            if (eligible.size != ids.size) failure(KeePassFailureCode.INVALID_OPERATION)
            inspect(eligible.asSequence().map { it.id to current.projection.entry(uuid(it.id)).second })
        }
    }

    override suspend fun passwordRisks(revision: String, ids: Set<String>) = inspectLogins(revision, ids, true) { entries ->
        val weak = mutableSetOf<String>()
        val reused = mutableSetOf<String>()
        val first = hashMapOf<String, String>()
        for ((id, entry) in entries) {
            val password = entry.fields["Password"]?.content.orEmpty()
            if (password.contains("{REF:", ignoreCase = true)) continue
            if (com.monicapass.kmp.domain.isWeakPassword(password)) weak += id
            if (password.isNotEmpty()) first.putIfAbsent(password, id)?.let { previous ->
                reused += previous
                reused += id
            }
        }
        KeePassPasswordRisks(weak, reused)
    }

    override suspend fun privateMatches(revision: String, ids: Set<String>, query: String, notes: Boolean) =
        inspectLogins(revision, ids, false) { entries ->
            require(query.isNotBlank())
            val field = if (notes) "Notes" else "UserName"
            entries.mapNotNull { (id, entry) ->
                val text = entry.fields[field]?.content.orEmpty()
                id.takeIf { !text.contains("{REF:", true) && text.contains(query, true) }
            }.toSet()
        }

    override suspend fun inspect(revision: String): KeePassInspection {
        validateRevision(revision)
        return read { current ->
            if (current.revision != revision) failure(KeePassFailureCode.CONFLICT)
            val report = current.db.inspectTools()
            if (current.reasons.any { it != KeePassReadOnlyReason.SOURCE_READ_ONLY }) report.copy(valid = false) else report
        }
    }

    override suspend fun icon(revision: String, id: String) = read { current ->
        if (current.revision != revision) failure(KeePassFailureCode.CONFLICT)
        current.db.content.meta.customIcons[uuid(id)]?.data?.takeIf { it.boundedPng() }?.copyOf()
    }

    override suspend fun applyChange(revision: String, change: KeePassChange) = mutate(revision) { db ->
        when (change) {
            is KeePassChange.Transfer -> db.withRoot(transfer(db, change)).also {
                if (change.copy) KdbxDatabaseCompare.validateDependencies(it)
            }
            is KeePassChange.Icon, is KeePassChange.RemoveIcons -> db.withContent(db.content.copy(meta = db.changeIcons(change)))
            is KeePassChange.Tags -> {
                val ids = change.entries.mapTo(hashSetOf()) { uuid(it) }
                ids.forEach { activeGroup(entry(it).first.uuid) }
                if (change.tags.isEmpty() || change.tags.any { it.isBlank() || it.length > 4096 || ';' in it || ',' in it })
                    failure(KeePassFailureCode.INVALID_OPERATION)
                val keys = change.tags.mapTo(hashSetOf()) { it.lowercase() }
                db.withRoot(db.content.group.mapEntries { item ->
                    if (item.uuid !in ids) return@mapEntries item
                    val tags = if (change.remove) item.tags.filterNot { it.lowercase() in keys }
                    else item.tags + change.tags.distinctBy { it.lowercase() }.filterNot { tag -> item.tags.any { it.equals(tag, true) } }
                    editHistory(db, item, item.copy(tags = tags))
                })
            }
            is KeePassChange.TrimHistory -> {
                if (change.keep < 0 || !db.inspectTools().valid) failure(KeePassFailureCode.INVALID_OPERATION)
                db.withRoot(db.content.group.mapEntries { item ->
                    if (item.history.size <= change.keep) return@mapEntries item
                    val keep = item.history.indices.sortedBy { item.history[it].times?.lastModificationTime ?: Instant.MIN }
                        .takeLast(change.keep).toSet()
                    item.copy(history = item.history.filterIndexed { index, _ -> index in keep })
                })
            }
        }
    }

    private fun Group.mapEntries(edit: (Entry) -> Entry): Group =
        copy(entries = entries.map(edit), groups = groups.map { it.mapEntries(edit) })

    override suspend fun streamAttachment(id: String, name: String, historyIndex: Int?, revision: String,
        consume: (ByteArray, Int) -> Unit) {
        val token = generation.get()
        val context = currentCoroutineContext()
        validateRevision(revision)
        read { current ->
            if (current.revision != revision) failure(KeePassFailureCode.CONFLICT)
            val item = historical(current.projection.entry(uuid(id)).second, historyIndex)
            val ref = item.binaries.singleOrNull { it.name == name } ?: failure(KeePassFailureCode.NOT_FOUND)
            val binary = current.db.binaries[ref.hash] ?: failure(KeePassFailureCode.INVALID_FORMAT)
            val chunk = ByteArray(32 * 1024)
            try {
                binary.inputStream().use { input ->
                    var remaining = MAX_ATTACHMENT_BYTES
                    while (true) {
                        context.ensureActive()
                        checkGeneration(token)
                        val count = input.read(chunk)
                        if (count < 0) break
                        remaining -= count
                        if (remaining < 0) failure(KeePassFailureCode.RESOURCE_LIMIT)
                        consume(chunk, count)
                    }
                }
            } finally { chunk.fill(0) }
        }
        validateRevision(revision)
    }

    override suspend fun readAttachment(id: String, name: String, historyIndex: Int?) = read { current ->
        val (_, entry) = current.projection.entry(uuid(id))
        val ref = historical(entry, historyIndex).binaries.singleOrNull { it.name == name } ?: failure(KeePassFailureCode.NOT_FOUND)
        val binary = current.db.binaries[ref.hash] ?: failure(KeePassFailureCode.INVALID_FORMAT)
        binary.readBounded(MAX_ATTACHMENT_BYTES)
    }
    override suspend fun addAttachment(id: String, name: String, bytes: ByteArray): NativeKeePassWorkspace {
        validateName(name)
        if (bytes.size > MAX_ATTACHMENT_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        val copy = bytes.copyOf()
        return mutate { db ->
            val binary = BinaryData.Uncompressed(db is KeePassDatabase.Ver4x, copy)
            val prepared = db.modifyBinaries { it + (binary.hash to binary) }
            changeEntry(prepared, uuid(id)) { entry ->
                if (entry.binaries.any { it.name == name }) failure(KeePassFailureCode.INVALID_OPERATION)
                editHistory(prepared, entry, entry.copy(binaries = entry.binaries + BinaryReference(binary.hash, name)))
            }
        }
    }
    override suspend fun removeAttachment(id: String, name: String) = mutate { db ->
        changeEntry(db, uuid(id)) { entry ->
            if (entry.binaries.none { it.name == name }) failure(KeePassFailureCode.NOT_FOUND)
            editHistory(db, entry, entry.copy(binaries = entry.binaries.filterNot { it.name == name }))
        }
    }

    private fun snapshot(current: State): NativeKeePassWorkspace {
        val db = current.db
        val projection = current.projection
        val writable = current.reasons.isEmpty() && source.writable
        current.workspace?.get()?.takeIf { it.writable == writable }?.let { return it }
        val groups = mutableListOf<NativeKeePassGroup>()
        val entries = mutableListOf<NativeKeePassEntry>()
        fun walk(group: Group, parent: UUID?, deleted: Boolean, allowFill: Boolean, allowCatalog: Boolean) {
            val recycled = deleted || group.uuid == db.content.meta.recycleBinUuid
            val groupFill = allowFill && !recycled && group.times?.expires != true && group.enableAutoType != app.keemobile.kotpass.constants.GroupOverride.Disabled &&
                group.enableSearching != app.keemobile.kotpass.constants.GroupOverride.Disabled && group.defaultAutoTypeSequence.isNullOrBlank()
            val catalog = allowCatalog && !recycled && group.uuid != db.content.meta.entryTemplatesGroup &&
                group.enableSearching != app.keemobile.kotpass.constants.GroupOverride.Disabled
            groups += NativeKeePassGroup(group.uuid.toString(), parent?.toString(), group.name, group.notes, recycled,
                writable, group.options(), acceptsLoginMoves = writable && catalog && groupFill)
            entries += group.entries.map { entry ->
                val policy = entry.autoType
                fun plainField(name: String): Boolean {
                    val field = entry.fields[name] as? EntryValue.Plain ?: return false
                    return '{' !in field.content
                }
                val plain = listOf("Title","UserName","URL").none { field ->
                    KeePassFieldReferenceResolver.getRawFieldValue(entry,field).contains("{REF:", ignoreCase = true)
                }
                val type = if (catalog && entry.times?.expires != true && entry.fields.keys.none { it.equals("_etm_template",true) } &&
                    entry.fields["Title"] is EntryValue.Plain && !KeePassFieldReferenceResolver.getRawFieldValue(entry,"Title").contains("{REF:", true) &&
                    entry.fields.keys.count { it.equals("MonicaItemType",true) } == 1)
                    (entry.fields["MonicaItemType"] as? EntryValue.Plain)?.content?.trim()?.uppercase()?.takeIf {
                        it in setOf("NOTE","TOTP","BANK_CARD","DOCUMENT","BILLING_ADDRESS","PAYMENT_ACCOUNT","PASSKEY","STEAM_MAFILE")
                    } else null
                val simpleLogin = groupFill && plain && entry.overrideUrl.isBlank() &&
                    (policy == null || policy.enabled && policy.defaultSequence.isNullOrBlank() &&
                        policy.items.isEmpty() && policy.obfuscation == app.keemobile.kotpass.constants.AutoTypeObfuscation.None)
                summary(entry, group, recycled, writable, projection).copy(catalogType = type, searchable = catalog,
                    passwordListEligible = catalog && entry.fields["MonicaItemType"]?.content?.uppercase() !in
                        setOf("NOTE", "TOTP", "BANK_CARD", "DOCUMENT", "BILLING_ADDRESS", "PAYMENT_ACCOUNT", "PASSKEY", "STEAM_MAFILE") &&
                        entry.fields.keys.none { it.equals("_etm_template", true) } &&
                        entry.fields["MonicaIsArchived"]?.content?.lowercase() !in setOf("true", "1"),
                    overviewEligible = catalog && entry.times?.expires != true && entry.fields.keys.none { it.equals("_etm_template", true) } &&
                        entry.fields["Title"] is EntryValue.Plain && !KeePassFieldReferenceResolver.getRawFieldValue(entry,"Title").contains("{REF:", true),
                    plainLoginTitle = catalog && entry.fields.keys.none { it.equals("_etm_template", true) } && type == null && plainField("Title"),
                    plainLoginUsername = plainField("UserName"),
                    plainLoginUrl = plainField("URL"),
                    favorite = entry.tags.any { it.equals("favorite", true) } || hasPasswordFavoriteFlag { name ->
                        if (entry.fields.containsKey(name)) projection.value(entry, name) else null
                    },
                    fillEligible = simpleLogin && entry.times?.expires != true,
                    reportEligible = simpleLogin && catalog && plainField("Title") &&
                        entry.fields.keys.none { it.equals("MonicaItemType", true) || it.equals("_etm_template", true) } &&
                        entry.fields["MonicaIsArchived"]?.content?.lowercase() !in setOf("true", "1"))
            }
            group.groups.forEach { walk(it, group.uuid, recycled, groupFill, catalog) }
        }
        walk(db.content.group, null, false, current.reasons.all { it == KeePassReadOnlyReason.SOURCE_READ_ONLY }, current.reasons.all { it == KeePassReadOnlyReason.SOURCE_READ_ONLY })
        return NativeKeePassWorkspace(db.content.meta.name, db.content.group.uuid.toString(),
            Collections.unmodifiableList(groups), Collections.unmodifiableList(entries), current.revision, writable,
            Collections.unmodifiableSet(current.reasons),
            db.content.meta.options(), db.header.version.isAtLeast(4, 1),
            Collections.unmodifiableMap(db.content.meta.customIcons.mapKeys { it.key.toString() }.mapValues { (id, icon) -> icon.name?.takeIf(String::isNotBlank) ?: id }),
            Collections.unmodifiableList(PredefinedIcon.entries.map { it.name }), db is KeePassDatabase.Ver4x,
            if (source is JvmLocalKeePassSource && writable) db.security() else null)
            .also { current.workspace = WeakReference(it) }
    }
    private fun summary(entry: Entry, group: Group, recycled: Boolean, writable: Boolean,
        projection: NativeKeePassFieldProjection) = NativeKeePassEntry(
        entry.uuid.toString(), group.uuid.toString(), projection.value(entry, "Title"),
        projection.value(entry, "UserName"), projection.value(entry, "URL"), recycled, entry.history.size, writable,
        KeePassFieldReferenceResolver.getRawFieldValue(entry, "Title"),
        tags = Collections.unmodifiableList(entry.tags),
        expiresAt = entry.times?.takeIf { it.expires }?.expiryTime?.toEpochMilli(),
    )
    private fun detail(current: State, group: Group, entry: Entry, selected: Entry = entry): NativeKeePassEntryDetail {
        val projection = current.projection
        return NativeKeePassEntryDetail(
            summary(
                if (selected === entry) entry else selected.copy(uuid = entry.uuid),
                group, projection.isRecycled(group), current.reasons.isEmpty() && source.writable, projection,
            ),
            projection.fields(selected),
            selected.binaries.map { NativeKeePassAttachment(it.name, it.hash.hex()) }, selected.tags,
            selected.times?.takeIf { it.expires }?.expiryTime?.toEpochMilli(),
            current.revision,
            if (entry.history.size <= KEEPASS_HISTORY_PAGE_SIZE) entry.history.mapIndexed(projection::historyVersion) else emptyList(),
            selected.options(), historical = selected !== entry,
        )
    }
    private fun uuid(value: String) = try { UUID.fromString(value) } catch (_: Exception) { failure(KeePassFailureCode.INVALID_OPERATION) }
    private fun validateName(name: String) { if (name.isBlank() || name.length > 4096 || '\u0000' in name) failure(KeePassFailureCode.INVALID_OPERATION) }
    private fun now() = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    private fun times() = TimeData.create().let { it.copy(creationTime = now(), lastAccessTime = now(), lastModificationTime = now(), locationChanged = now()) }
    private fun touch(times: TimeData?) = times?.copy(lastModificationTime = now()) ?: times()
    private fun Entry.options() = NativeKeePassEntryOptions(overrideUrl, foregroundColor, backgroundColor,
        qualityCheck, times?.expires ?: false, times?.expiryTime?.toString(), autoType?.let { a ->
            NativeKeePassAutoType(a.enabled, a.obfuscation == app.keemobile.kotpass.constants.AutoTypeObfuscation.UseClipboard,
                a.defaultSequence, a.items.map { NativeKeePassWindowRule(it.window, it.keystrokeSequence) })
        }, icon.name, customIconUuid?.toString())
    private fun applyPatch(entry: Entry, patch: NativeKeePassEntryPatch, meta: Meta): Entry {
        if (patch.fields.map { it.name }.distinct().size != patch.fields.size || patch.fields.any { it.name in patch.removedFieldNames }) failure(KeePassFailureCode.INVALID_OPERATION)
        var fields = entry.fields.toMap() - patch.removedFieldNames
        for (field in patch.fields) {
            validateName(field.name)
            if (field.value.length > 1_000_000) failure(KeePassFailureCode.RESOURCE_LIMIT)
            val protected = fields[field.name] is EntryValue.Encrypted || field.protected || field.name == "Password" || meta.memoryProtection.any { it.value.removePrefix("Protect") == field.name }
            fields = fields + (field.name to if (protected) EntryValue.Encrypted(EncryptedValue.fromString(field.value)) else EntryValue.Plain(field.value))
        }
        if (patch.tags?.any { it.length > 4096 || ',' in it || ';' in it } == true) failure(KeePassFailureCode.INVALID_OPERATION)
        val changed = entry.copy(fields = EntryFields(fields), tags = patch.tags ?: entry.tags)
        val options = patch.options ?: return changed
        val oldOptions = entry.options()
        if (options == oldOptions) return changed
        require(options.overrideUrl.length <= 65536)
        for ((color, old) in listOf(options.foregroundColor to oldOptions.foregroundColor, options.backgroundColor to oldOptions.backgroundColor))
            require(color == old || color.isNullOrEmpty() || Regex("#[0-9a-fA-F]{6}").matches(color))
        val time = if (options.expires == oldOptions.expires && options.expiryUtc == oldOptions.expiryUtc) entry.times else {
            val expiry = options.expiryUtc?.takeIf { it.isNotBlank() }?.let(Instant::parse)
            require(!options.expires || expiry != null)
            (entry.times ?: times()).copy(expires = options.expires, expiryTime = expiry)
        }
        val autoType = if (options.autoType == oldOptions.autoType) entry.autoType else options.autoType?.let { a ->
            require(a.rules.size <= 512 && a.defaultSequence.orEmpty().length <= 65536)
            require(a.rules.all { it.window.length <= 8192 && it.sequence.length <= 65536 })
            AutoTypeData(a.enabled, if (a.useClipboard) app.keemobile.kotpass.constants.AutoTypeObfuscation.UseClipboard
                else app.keemobile.kotpass.constants.AutoTypeObfuscation.None,
                a.defaultSequence, a.rules.map { AutoTypeItem(it.window, it.sequence) })
        }
        val icon = PredefinedIcon.entries.singleOrNull { it.name == options.iconName } ?: failure(KeePassFailureCode.INVALID_OPERATION)
        val customIcon = options.customIconId?.let { uuid(it) }
        require(customIcon == null || customIcon in meta.customIcons)
        return changed.copy(icon = icon, customIconUuid = customIcon, overrideUrl = options.overrideUrl, foregroundColor = options.foregroundColor,
            backgroundColor = options.backgroundColor, qualityCheck = options.qualityCheck, times = time, autoType = autoType)
    }
    private fun editHistory(db: KeePassDatabase, old: Entry, updated: Entry) = historyPolicy.edit(old, db.content.meta, db.binaries) { updated }
    private fun historical(entry: Entry, index: Int?) = if (index == null) entry else entry.history.getOrNull(index) ?: failure(KeePassFailureCode.NOT_FOUND)
    private fun NativeKeePassFieldProjection.changeEntry(db: KeePassDatabase, id: UUID, block: (Entry) -> Entry): KeePassDatabase {
        val (owner, original) = entry(id)
        val updated = block(original)
        if (updated === original) return db
        return db.withRoot(changeGroup(db.content.group, owner.uuid) { group ->
            group.copy(entries = group.entries.map { if (it.uuid == id) updated else it })
        })
    }
    private fun KeePassDatabase.withRoot(root: Group) = withContent(content.copy(group = root))
    private fun KeePassDatabase.withContent(content: DatabaseContent): KeePassDatabase = when (this) {
        is KeePassDatabase.Ver3x -> copy(content = content)
        is KeePassDatabase.Ver4x -> copy(content = content)
    }
    private fun NativeKeePassFieldProjection.appendToRecycle(db: KeePassDatabase, append: (Group) -> Group): KeePassDatabase {
        val meta = db.content.meta
        val binId = meta.recycleBinUuid?.takeIf { containsGroup(it) }
        val root = db.content.group
        if (binId != null) {
            val enabled = if (meta.recycleBinEnabled) meta else meta.copy(recycleBinEnabled = true, recycleBinChanged = now())
            return db.withContent(db.content.copy(group = changeGroup(root, binId, append), meta = enabled))
        }
        // The brand new bin is not in the original revision's index.
        val bin = append(Group.createRecycleBin("Recycle Bin").copy(times = times()))
        return db.withContent(db.content.copy(group = root.copy(groups = root.groups + bin),
            meta = meta.copy(recycleBinEnabled = true, recycleBinUuid = bin.uuid, recycleBinChanged = now())))
    }

    private fun Entry.movedFrom(parent: UUID, db: KeePassDatabase) = copy(
        previousParentGroup = if (db.header.version.isAtLeast(4, 1)) parent else previousParentGroup,
        times = (times ?: this@JvmNativeKeePassSession.times()).copy(locationChanged = now()),
    )

    private fun NativeKeePassFieldProjection.removeEntry(root: Group, owner: UUID, id: UUID) =
        changeGroup(root, owner) { group -> group.copy(entries = group.entries.filterNot { it.uuid == id }) }

    private fun NativeKeePassFieldProjection.moveEntry(db: KeePassDatabase, id: UUID, targetId: UUID): KeePassDatabase {
        val (source, item) = entry(id)
        activeGroup(targetId)
        if (source.uuid == targetId) return db
        val root = removeEntry(db.content.group, source.uuid, id)
        return db.withRoot(changeGroup(root, targetId) { it.copy(entries = it.entries + item.movedFrom(source.uuid, db)) })
    }

    private fun NativeKeePassFieldProjection.detachGroup(db: KeePassDatabase, source: Group): Pair<Group, Group> {
        if (source.uuid == db.content.meta.recycleBinUuid) failure(KeePassFailureCode.INVALID_OPERATION)
        val parent = parentOf(source.uuid) ?: failure(KeePassFailureCode.INVALID_OPERATION)
        val root = changeGroup(db.content.group, parent.uuid) { group ->
            group.copy(groups = group.groups.filterNot { it.uuid == source.uuid })
        }
        val moved = source.copy(previousParentGroup = if (db.header.version.isAtLeast(4, 1)) parent.uuid else source.previousParentGroup,
            times = (source.times ?: times()).copy(locationChanged = now()))
        return root to moved
    }

    private fun NativeKeePassFieldProjection.moveGroup(db: KeePassDatabase, id: UUID, targetId: UUID): KeePassDatabase {
        val source = group(id)
        activeGroup(targetId)
        if (isAncestor(id, targetId)) failure(KeePassFailureCode.INVALID_OPERATION)
        val (root, moved) = detachGroup(db, source)
        return db.withRoot(changeGroup(root, targetId) { it.copy(groups = it.groups + moved) })
    }
    private fun KdbxCredentials.toNative(): Credentials {
        if (password == null && keyFileBytes == null) failure(KeePassFailureCode.INVALID_CREDENTIALS)
        if (keyFileBytes?.size?.let { it > 1024 * 1024 } == true) failure(KeePassFailureCode.RESOURCE_LIMIT)
        keyFileBytes?.let { bytes ->
            if (bytes.toString(Charsets.UTF_8).trimStart().removePrefix("\uFEFF").trimStart().startsWith("<")) {
                val reader = javax.xml.parsers.SAXParserFactory.newInstance().newSAXParser().xmlReader
                reader.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
                reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                reader.parse(org.xml.sax.InputSource(bytes.inputStream()))
            }
        }
        return when {
            password != null && keyFileBytes != null -> Credentials.from(EncryptedValue.fromString(password), keyFileBytes.copyOf())
            password != null -> Credentials.from(EncryptedValue.fromString(password))
            else -> Credentials.from(keyFileBytes!!.copyOf())
        }
    }
    private fun decode(bytes: ByteArray, credentials: Credentials, compatibility: KeePassCompatibility): KeePassDatabase = translate {
        KeePassDatabase.decode(bytes.inputStream(), credentials, contentParser = NativeKeePassXmlParser(compatibility.reasons), cipherProviders = compatibility.ciphers)
    }
    private fun encode(db: KeePassDatabase): ByteArray = translate { db.encodeNative() }
    private inline fun <T> translate(block: () -> T): T = try { block() } catch (e: CancellationException) { throw e }
        catch (e: KeePassProviderException) { throw e }
        catch (e: Exception) {
            failure(if (e.javaClass.name.contains("CryptoError") || e.javaClass.name.contains("KeyfileError")) KeePassFailureCode.INVALID_CREDENTIALS else KeePassFailureCode.INVALID_FORMAT)
        }

    private fun sameNativeContent(expected: KeePassDatabase, actual: KeePassDatabase): Boolean {
        fun normalized(times: TimeData?) = times?.copy(
            creationTime = times.creationTime?.truncatedTo(ChronoUnit.SECONDS), lastModificationTime = times.lastModificationTime?.truncatedTo(ChronoUnit.SECONDS),
            lastAccessTime = times.lastAccessTime?.truncatedTo(ChronoUnit.SECONDS), expiryTime = times.expiryTime?.truncatedTo(ChronoUnit.SECONDS), locationChanged = times.locationChanged?.truncatedTo(ChronoUnit.SECONDS),
        )
        // Compare protected values in order without materializing a textual copy of every
        // entry and history version. KDBX timestamps have second precision.
        val noFields = EntryFields(emptyMap())
        fun entryHeader(value: Entry) = value.copy(fields = noFields, history = emptyList(), times = normalized(value.times))
        fun sameEntry(left: Entry, right: Entry): Boolean {
            if (left.fields.size != right.fields.size || left.history.size != right.history.size ||
                entryHeader(left) != entryHeader(right)) return false
            val other = right.fields.entries.iterator()
            for ((name, field) in left.fields) {
                val (key, value) = other.next()
                if (name != key || (field is EntryValue.Encrypted) != (value is EntryValue.Encrypted) ||
                    field.content != value.content) return false
            }
            return left.history.indices.all { sameEntry(left.history[it], right.history[it]) }
        }
        fun groupHeader(value: Group) = value.copy(groups = emptyList(), entries = emptyList(), times = normalized(value.times))
        fun sameGroup(left: Group, right: Group): Boolean =
            left.entries.size == right.entries.size && left.groups.size == right.groups.size &&
                groupHeader(left) == groupHeader(right) &&
                left.entries.indices.all { sameEntry(left.entries[it], right.entries[it]) } &&
                left.groups.indices.all { sameGroup(left.groups[it], right.groups[it]) }
        return sameGroup(expected.content.group, actual.content.group) &&
            metadataAndBinaryHash(expected).contentEquals(metadataAndBinaryHash(actual))
    }

    private fun metadataAndBinaryHash(db: KeePassDatabase): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val length = java.nio.ByteBuffer.allocate(4)
        fun text(value: Any?) {
            val bytes = value?.toString()?.toByteArray(Charsets.UTF_8) ?: byteArrayOf()
            length.clear()
            digest.update(length.putInt(bytes.size).array())
            digest.update(bytes)
            bytes.fill(0)
        }
        val meta = db.content.meta
        text(listOf(meta.generator, meta.settingsChanged?.truncatedTo(ChronoUnit.SECONDS), meta.name, meta.nameChanged?.truncatedTo(ChronoUnit.SECONDS), meta.description, meta.descriptionChanged?.truncatedTo(ChronoUnit.SECONDS), meta.defaultUser, meta.defaultUserChanged?.truncatedTo(ChronoUnit.SECONDS), meta.maintenanceHistoryDays, meta.color, meta.masterKeyChanged?.truncatedTo(ChronoUnit.SECONDS), meta.masterKeyChangeRec, meta.masterKeyChangeForce, meta.recycleBinEnabled, meta.recycleBinUuid, meta.recycleBinChanged?.truncatedTo(ChronoUnit.SECONDS), meta.entryTemplatesGroup, meta.entryTemplatesGroupChanged?.truncatedTo(ChronoUnit.SECONDS), meta.historyMaxItems, meta.historyMaxSize, meta.lastSelectedGroup, meta.lastTopVisibleGroup, meta.memoryProtection, meta.customData))
        for ((id, icon) in meta.customIcons) { text(id); digest.update(icon.data); text(icon.name); text(icon.lastModified?.truncatedTo(ChronoUnit.SECONDS)) }
        db.content.deletedObjects.forEach { text(it.copy(deletionTime = it.deletionTime.truncatedTo(ChronoUnit.SECONDS))) }
        // Compare decompressed bytes, since KDBX4 stores native binary data uncompressed.
        if (db.binaries.isNotEmpty()) {
            val buffer = ByteArray(32 * 1024)
            try {
                for ((_, binary) in db.binaries) {
                    text(binary.memoryProtection)
                    binary.inputStream().use { input ->
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
                            digest.update(buffer, 0, count)
                        }
                        text(total)
                    }
                }
            } finally { buffer.fill(0) }
        }
        return digest.digest()
    }
}
