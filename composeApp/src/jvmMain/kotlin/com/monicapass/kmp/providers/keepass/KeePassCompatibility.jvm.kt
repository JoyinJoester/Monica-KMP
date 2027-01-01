package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.format.BaseCiphers
import app.keemobile.kotpass.cryptography.format.CipherProvider
import app.keemobile.kotpass.cryptography.format.TwofishCipher
import app.keemobile.kotpass.models.*
import org.redundent.kotlin.xml.PrintOptions
import app.keemobile.kotpass.xml.XmlContentParser
import org.redundent.kotlin.xml.Node
import org.redundent.kotlin.xml.TextElement
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.InputStream
import java.io.DataInputStream
import java.io.FilterInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

internal const val MAX_NATIVE_BYTES = 64 * 1024 * 1024
// Bound total XML work independently of the tree retained during decoding.
internal const val MAX_NATIVE_XML_NODES = 2_000_000
private const val MAX_RESIDENT_XML_NODES = 500_000
internal fun failure(code: KeePassFailureCode): Nothing = throw KeePassProviderException(code)
private class LimitedInput(input: InputStream, private var remaining: Int) : FilterInputStream(input) {
    private fun account(count: Int) {
        if (count > remaining) failure(KeePassFailureCode.RESOURCE_LIMIT)
        if (count > 0) remaining -= count
    }
    override fun read(): Int = super.read().also { if (it >= 0) account(1) }
    override fun read(bytes: ByteArray, off: Int, len: Int): Int =
        super.read(bytes, off, minOf(len, remaining + 1)).also(::account)
    override fun skip(n: Long): Long = super.skip(minOf(n, remaining + 1L)).also { account(it.toInt()) }
}

internal fun InputStream.readLimited(limit: Int): ByteArray {
    val buffer = okio.Buffer()
    buffer.readFrom(LimitedInput(this, limit))
    return buffer.readByteArray()
}

internal fun BinaryData.boundedSize(limit: Int): Int {
    if (this is BinaryData.Uncompressed) {
        if (rawContent.size > limit) failure(KeePassFailureCode.RESOURCE_LIMIT)
        return rawContent.size
    }
    val chunk = ByteArray(32 * 1024)
    try {
        return LimitedInput(inputStream(), limit).use { input ->
            var total = 0
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                total += count
            }
            total
        }
    } finally { chunk.fill(0) }
}

internal fun BinaryData.readBounded(limit: Int): ByteArray {
    if (this is BinaryData.Uncompressed) {
        if (rawContent.size > limit) failure(KeePassFailureCode.RESOURCE_LIMIT)
        return rawContent.copyOf()
    }
    return inputStream().use { it.readLimited(limit) }
}

/** Runs a bounded binary consumer without copying uncompressed Kotpass data. */
internal inline fun <T> BinaryData.withBoundedBytes(limit: Int, block: (ByteArray) -> T): T {
    if (this is BinaryData.Uncompressed) {
        if (rawContent.size > limit) failure(KeePassFailureCode.RESOURCE_LIMIT)
        return block(rawContent)
    }
    val bytes = inputStream().use { it.readLimited(limit) }
    return try {
        block(bytes)
    } finally {
        bytes.fill(0)
    }
}

/** Audit before invoking kotpass: its native header readers allocate declared binary lengths. */
internal class KeePassCompatibility(private val bytes: ByteArray) {
    val reasons = mutableSetOf<KeePassReadOnlyReason>()
    private val cursor = Cursor(bytes)
    val major: Int
    private val minor: Int
    private var compressed = false
    private var startBytes = 32
    init {
        if (bytes.size < 12) failure(KeePassFailureCode.INVALID_FORMAT)
        if (bytes.size > MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        if (cursor.int() != 0x9aa2d903.toInt() || cursor.int() != 0xb54bfb67.toInt()) failure(KeePassFailureCode.INVALID_FORMAT)
        val version = cursor.int()
        major = version ushr 16
        minor = version and 0xffff
        if (major !in 3..4) failure(KeePassFailureCode.INVALID_FORMAT)
        if (minor > 1) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
        val ids = mutableSetOf<Int>()
        while (true) {
            val id = cursor.byte()
            val size = if (major == 3) cursor.short() else cursor.int()
            val data = cursor.bytes(size)
            if (!ids.add(id)) failure(KeePassFailureCode.INVALID_FORMAT)
            if (major == 3 && id in setOf(11, 12) || major == 4 && id in setOf(5, 6, 8, 9, 10)) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
            when (id) {
                0 -> break
                1 -> reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                3 -> compressed = Cursor(data).int() == 1
                6 -> bound(Cursor(data).ulong(), 20_000_000UL)
                9 -> startBytes = data.size
                11 -> auditDictionary(data, true)
                12 -> auditDictionary(data, false)
            }
            if (id !in 0..12) failure(KeePassFailureCode.INVALID_FORMAT)
        }
        if (major == 4) {
            cursor.bytes(64)
            while (true) {
                cursor.skip(32)
                val size = cursor.int()
                if (size == 0) break
                cursor.skip(size)
            }
            if (cursor.remaining != 0) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
        }
    }

    private fun auditDictionary(data: ByteArray, kdf: Boolean) {
        val c = Cursor(data)
        if (c.short() != 0x100) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
        val names = mutableSetOf<String>()
        while (true) {
            val type = c.byte()
            if (type == 0) break
            val key = c.bytes(c.int()).toString(Charsets.UTF_8)
            val value = c.bytes(c.int())
            if (!names.add(key)) failure(KeePassFailureCode.INVALID_FORMAT)
            if (type !in setOf(4, 5, 8, 12, 13, 24, 66)) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
            if (kdf) {
                if (key !in setOf("\$UUID", "R", "S", "P", "M", "I", "V", "K", "A")) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                when (key) {
                    "R" -> bound(Cursor(value).ulong(), 20_000_000UL)
                    "M" -> bound(Cursor(value).ulong(), 256UL * 1024UL * 1024UL)
                    "I" -> bound(Cursor(value).ulong(), 32UL)
                    "P" -> bound(Cursor(value).int().toUInt().toULong(), 16UL)
                }
            }
        }
        if (c.remaining != 0) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
    }
    private fun bound(value: ULong, max: ULong) { if (value == 0UL || value > max) failure(KeePassFailureCode.RESOURCE_LIMIT) }

    val ciphers: List<CipherProvider> get() = (BaseCiphers.entries + TwofishCipher).map { base ->
        object : CipherProvider by base {
            override fun decrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
                val plain = base.decrypt(key, iv, data)
                try {
                    val payload = if (major == 3) {
                        val c = Cursor(plain)
                        c.skip(startBytes)
                        payloadBlocks(c)
                    } else plain.inputStream()
                    val expanded = if (compressed) GZIPInputStream(payload, 32 * 1024) else payload
                    DataInputStream(LimitedInput(expanded, MAX_NATIVE_BYTES)).use { input ->
                        val buffer = ByteArray(32 * 1024)
                        try {
                            if (major == 4) auditInnerHeader(input, buffer)
                            // Consume the trailer too, checking both total expansion and gzip CRC.
                            while (input.read(buffer) >= 0) Unit
                        } finally { buffer.fill(0) }
                    }
                    return plain
                } catch (error: Throwable) {
                    plain.fill(0)
                    throw error
                }
            }
        }
    }
    private fun auditInnerHeader(input: DataInputStream, buffer: ByteArray) {
        val ids = mutableSetOf<Int>()
        val binaryHashes = mutableSetOf<String>()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        while (true) {
            val id = input.readUnsignedByte()
            val size = Integer.reverseBytes(input.readInt())
            if (size !in 0..MAX_NATIVE_BYTES) failure(KeePassFailureCode.INVALID_FORMAT)
            if (id != 3 && !ids.add(id)) failure(KeePassFailureCode.INVALID_FORMAT)
            when (id) {
                0 -> { if (size != 0) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER; return }
                1 -> if (size != 4) failure(KeePassFailureCode.INVALID_FORMAT)
                2 -> if (size !in 1..128) failure(KeePassFailureCode.RESOURCE_LIMIT)
                3 -> {
                    if (size == 0) failure(KeePassFailureCode.INVALID_FORMAT)
                    if (input.readUnsignedByte() !in 0..1) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                    var remaining = size - 1
                    while (remaining > 0) {
                        val count = minOf(remaining, buffer.size)
                        input.readFully(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        remaining -= count
                    }
                    if (!binaryHashes.add(digest.digest().toHexString())) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                    continue
                }
                else -> reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
            }
            var remaining = size
            while (remaining > 0) {
                val count = minOf(remaining, buffer.size)
                input.readFully(buffer, 0, count)
                remaining -= count
            }
        }
    }
    // Validate the complete framing even if gzip stops at the end of its first member.
    // Replay the bounded slices lazily so tiny KDBX3 blocks do not accumulate in memory.
    private fun payloadBlocks(cursor: Cursor): InputStream {
        val input = cursor.duplicate()
        while (true) {
            cursor.skip(36)
            val size = cursor.int()
            if (size == 0) break
            cursor.skip(size)
        }
        if (cursor.remaining != 0) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
        val blocks = sequence {
            while (true) {
                input.skip(36)
                val size = input.int()
                if (size == 0) break
                yield(input.stream(size))
            }
        }.iterator()
        return java.io.SequenceInputStream(object : java.util.Enumeration<InputStream> {
            override fun hasMoreElements() = blocks.hasNext()
            override fun nextElement() = blocks.next()
        })
    }
}

private class Cursor(private val bytes: ByteArray, private var offset: Int = 0) {
    fun duplicate() = Cursor(bytes, offset)
    val remaining get() = bytes.size - offset
    fun skip(size: Int) {
        if (size < 0 || size > remaining || size > MAX_NATIVE_BYTES) failure(KeePassFailureCode.INVALID_FORMAT)
        offset += size
    }
    fun stream(size: Int): InputStream {
        skip(size)
        return bytes.inputStream(offset - size, size)
    }
    fun bytes(size: Int): ByteArray {
        skip(size)
        return bytes.copyOfRange(offset - size, offset)
    }
    fun byte() = bytes(1)[0].toInt() and 0xff
    fun short() = ByteBuffer.wrap(bytes(2)).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff
    fun int() = ByteBuffer.wrap(bytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
    fun ulong() = ByteBuffer.wrap(bytes(8)).order(ByteOrder.LITTLE_ENDIAN).long.toULong()
}

/** Mirrors Android's whitespace/CR/tag fixes, with a strict native preservation write gate. */
internal class NativeKeePassXmlParser(val reasons: MutableSet<KeePassReadOnlyReason>) : XmlContentParser {
    override fun unmarshalContent(source: InputStream, contextBlock: (Meta) -> XmlContext.Decode): DatabaseContent {
        val handler = Handler(contextBlock)
        val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.entityResolver = handler
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        try {
            reader.parse(InputSource(LimitedInput(source, MAX_NATIVE_BYTES)))
            return handler.content()
        } catch (error: SAXException) {
            // Xerces may wrap a typed limit failure from a SAX callback.
            throw (error.exception as? KeePassProviderException ?: error)
        } finally {
            auditedMeta = null
            attributes.clear()
            nativeIds.clear()
        }
    }

    override fun unmarshalContent(xmlData: ByteArray, contextBlock: (Meta) -> XmlContext.Decode): DatabaseContent {
        if (xmlData.size > MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
        return unmarshalContent(xmlData.inputStream(), contextBlock)
    }

    private fun Handler.content(): DatabaseContent {
        val root = root ?: failure(KeePassFailureCode.INVALID_FORMAT)
        if (root.nodeName != "KeePassFile") failure(KeePassFailureCode.INVALID_FORMAT)
        val meta = meta ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val context = context ?: failure(KeePassFailureCode.INVALID_FORMAT)
        auditReferences(root, context.binaries.size)
        audit(root, null)
        if (!context.version.isAtLeast(4, 1)) auditOldVersion(root)
        val rootNode = root.firstOrNull("Root") ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val groupNode = rootNode.firstOrNull("Group") ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val group = invokeXml("GroupKt", "unmarshalGroup", context, groupNode) as Group
        val deleted = rootNode.firstOrNull("DeletedObjects")?.nodes().orEmpty().mapNotNull {
            invokeXml("DeletedObjectKt", "unmarshalDeletedObject", it) as DeletedObject?
        }
        return DatabaseContent(meta, restoreGroup(group, groupNode), deleted)
    }
    override fun marshalContent(context: XmlContext.Encode, content: DatabaseContent, pretty: Boolean): String {
        return buildString { writeContent(context, content) { append(it) } }
    }

    // Keep protected values in the same salt-stream order as Kotpass's group traversal.
    internal fun writeContent(context: XmlContext.Encode, content: DatabaseContent, limit: Int = MAX_NATIVE_BYTES, emit: (String) -> Unit) {
        val options = PrintOptions(pretty = false, singleLineTextElements = true)
        var remaining = limit
        fun write(text: String) {
            remaining -= text.length
            if (remaining < 0) failure(KeePassFailureCode.RESOURCE_LIMIT)
            emit(text)
        }
        fun render(owner: String, value: Any, openGroup: Boolean = false) {
            val node = invokeXml(owner, "marshal", value, context) as Node
            val output = StringBuilder()
            node.render(output, "", options)
            if (openGroup) {
                check(output.endsWith("</Group>"))
                output.setLength(output.length - "</Group>".length)
            }
            write(output.toString().replace("\r", "&#13;"))
        }
        fun group(value: Group) {
            render("GroupKt", value.copy(groups = emptyList(), entries = emptyList()), openGroup = true)
            value.groups.forEach(::group)
            value.entries.forEach { render("EntryKt", it) }
            write("</Group>")
        }
        write("<?xml version=\"1.0\" encoding=\"utf-8\"?><KeePassFile>")
        render("MetaKt", content.meta)
        write("<Root>")
        group(content.group)
        write("<DeletedObjects>")
        content.deletedObjects.forEach { render("DeletedObjectKt", it) }
        write("</DeletedObjects></Root></KeePassFile>")
    }

    private val xmlMethods = mutableMapOf<String, java.lang.reflect.Method>()
    private fun invokeXml(owner: String, name: String, vararg args: Any): Any? {
        val method = xmlMethods.getOrPut("$owner.$name") {
            Class.forName("app.keemobile.kotpass.xml.$owner").methods.single { it.name == name }
        }
        return try { method.invoke(null, *args) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
    }
    private fun Node.nodes() = children.filterIsInstance<Node>()
    private fun Node.textValue(): String {
        val only = children.singleOrNull()
        if (only is TextElement) return only.text
        return children.filterIsInstance<TextElement>().joinToString("") { it.text }
    }
    private fun Node.tags() = firstOrNull("Tags")?.textValue()?.split(',', ';')?.map(String::trim)?.filter(String::isNotEmpty)?.distinct().orEmpty()
    private fun Handler.restoreGroup(group: Group, node: Node): Group = group.copy(
        tags = node.tags(),
        groups = group.groups.zip(node.nodes().filter { it.nodeName == "Group" }) { g, n -> restoreGroup(g, n) },
        entries = entriesByGroup[node] ?: group.entries.zip(node.nodes().filter { it.nodeName == "Entry" }) { e, n -> restoreTags(e, n) },
    )
    private fun restoreTags(entry: Entry, node: Node): Entry = entry.copy(
        autoType = entry.autoType?.let { data ->
            val raw = node.firstOrNull("AutoType") ?: return@let data
            val associations = raw.nodes().filter { it.nodeName == "Association" }.mapNotNull { association ->
                val window = association.firstOrNull("Window")
                val sequence = association.firstOrNull("KeystrokeSequence")
                if (window == null || sequence == null) {
                    reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
                    null
                } else AutoTypeItem(window.textValue(), sequence.textValue())
            }
            if (raw.firstOrNull("DataTransferObfuscation")?.textValue()?.let { it !in setOf("0", "1") } == true)
                reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            data.copy(items = associations)
        },
        tags = node.tags(), history = entry.history.zip(node.firstOrNull("History")?.nodes().orEmpty()) { e, n -> restoreTags(e, n) },
    )
    private fun auditOldVersion(node: Node) {
        if (node.nodeName == "PreviousParentGroup" || node.nodeName == "QualityCheck") reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName == "Group" && node.firstOrNull("Tags")?.textValue()?.isNotBlank() == true) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if ((node.nodeName == "Item" || node.nodeName == "Icon") && node.firstOrNull("LastModificationTime") != null) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        node.nodes().forEach(::auditOldVersion)
    }
    private fun auditReferences(node: Node, count: Int) {
        if (node.nodeName == "Entry") node.nodes().filter { it.nodeName == "Binary" }.forEach { binary ->
            val ref = binary.firstOrNull("Value")?.let { attributes[it]?.get("Ref") }?.toIntOrNull()
            if (ref == null || ref !in 0 until count) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        node.nodes().forEach { auditReferences(it, count) }
    }
    private val booleanNodes = setOf("Enabled", "Expires", "IsExpanded", "QualityCheck", "RecycleBinEnabled", "ProtectTitle", "ProtectUserName", "ProtectPassword", "ProtectURL", "ProtectNotes")
    private val allowedChildren = mapOf(
        "KeePassFile" to setOf("Meta", "Root"),
        "Root" to setOf("Group", "DeletedObjects"),
        "Meta" to setOf("Generator", "HeaderHash", "SettingsChanged", "DatabaseName", "DatabaseNameChanged", "DatabaseDescription", "DatabaseDescriptionChanged", "DefaultUserName", "DefaultUserNameChanged", "MaintenanceHistoryDays", "Color", "MasterKeyChanged", "MasterKeyChangeRec", "MasterKeyChangeForce", "RecycleBinEnabled", "RecycleBinUUID", "RecycleBinChanged", "EntryTemplatesGroup", "EntryTemplatesGroupChanged", "HistoryMaxItems", "HistoryMaxSize", "LastSelectedGroup", "LastTopVisibleGroup", "MemoryProtection", "Binaries", "CustomIcons", "CustomData"),
        "Group" to setOf("UUID", "Name", "Notes", "IconID", "CustomIconUUID", "Times", "IsExpanded", "DefaultAutoTypeSequence", "EnableAutoType", "EnableSearching", "LastTopVisibleEntry", "PreviousParentGroup", "Tags", "Group", "Entry", "CustomData"),
        "Entry" to setOf("UUID", "IconID", "CustomIconUUID", "ForegroundColor", "BackgroundColor", "OverrideURL", "Times", "AutoType", "String", "Tags", "Binary", "History", "CustomData", "PreviousParentGroup", "QualityCheck"),
        "Times" to setOf("CreationTime", "LastModificationTime", "LastAccessTime", "ExpiryTime", "Expires", "UsageCount", "LocationChanged"),
        "MemoryProtection" to setOf("ProtectTitle", "ProtectUserName", "ProtectPassword", "ProtectURL", "ProtectNotes"),
        "AutoType" to setOf("Enabled", "DataTransferObfuscation", "DefaultSequence", "Association"),
        "Association" to setOf("Window", "KeystrokeSequence"),
        "History" to setOf("Entry"),
        "String" to setOf("Key", "Value"),
        "Binary" to setOf("Key", "Value"),
        "Binaries" to setOf("Binary"),
        "CustomIcons" to setOf("Icon"),
        "Icon" to setOf("UUID", "Data", "Name", "LastModificationTime"),
        "CustomData" to setOf("Item"),
        "Item" to setOf("Key", "Value", "LastModificationTime"),
        "DeletedObjects" to setOf("DeletedObject"),
        "DeletedObject" to setOf("UUID", "DeletionTime"),
    )
    private val repeatedChildren = mapOf(
        "Group" to setOf("Group", "Entry"),
        "Entry" to setOf("String", "Binary"),
        "History" to setOf("Entry"),
        "AutoType" to setOf("Association"),
        "CustomData" to setOf("Item"),
        "CustomIcons" to setOf("Icon"),
        "DeletedObjects" to setOf("DeletedObject"),
        "Binaries" to setOf("Binary"),
    )
    private var auditedMeta: Node? = null
    private fun audit(node: Node, parent: String?) {
        if (node === auditedMeta) return
        val children = node.nodes()
        val allowed = if (node.nodeName == "Binary" && parent != "Entry") emptySet()
            else allowedChildren[node.nodeName].orEmpty()
        if (children.any { it.nodeName !in allowed }) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        val repeated = repeatedChildren[node.nodeName].orEmpty()
        if (children.size > 1) {
            val seen = HashSet<String>()
            if (children.any { it.nodeName !in repeated && !seen.add(it.nodeName) }) {
                reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            }
        }
        val attrAllowed = when {
            node.nodeName == "Value" && parent == "String" -> setOf("Protected")
            node.nodeName == "Value" && parent == "Binary" -> setOf("Ref")
            node.nodeName == "Binary" && parent == "Binaries" -> setOf("ID", "Compressed", "Protected")
            else -> emptySet()
        }
        // Attributes are recorded independently, so unknown native extensions cannot disappear.
        if (attributes[node]?.keys?.any { it !in attrAllowed } == true) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName == "Entry" || node.nodeName == "CustomData") {
            val names = children.filter { it.nodeName == if (node.nodeName == "Entry") "String" else "Item" }.map { it.firstOrNull("Key")?.textValue() }
            if (names.any { it == null } || names.distinct().size != names.size) reasons += KeePassReadOnlyReason.DUPLICATE_FIELDS
        }
        if (node.nodeName == "Group" || node.nodeName == "Entry" && parent != "History") {
            val id = node.firstOrNull("UUID")?.textValue()
            if (id == null || !nativeIds.add(id)) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        if (node.nodeName == "CustomIcons") {
            val ids = children.map { it.firstOrNull("UUID")?.textValue() }
            if (ids.any { it == null } || ids.distinct().size != ids.size) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        if (node.nodeName == "Binaries") {
            val ids = children.map { attributes[it]?.get("ID") }
            if (ids.any { it == null } || ids.distinct().size != ids.size) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            if (ids.map { it?.toIntOrNull() }.sortedBy { it ?: -1 } != children.indices.toList()) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            if (children.map { it.textValue() }.distinct().size != children.size) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            if (children.any { attributes[it]?.get("Protected").equals("True", true) }) failure(KeePassFailureCode.INVALID_FORMAT)
            if (children.any { attributes[it]?.containsKey("Protected") == true }) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        if (node.nodeName == "Entry") {
            val names = children.filter { it.nodeName == "Binary" }.map { it.firstOrNull("Key")?.textValue() }
            if (names.any { it == null } || names.distinct().size != names.size) reasons += KeePassReadOnlyReason.DUPLICATE_FIELDS
        }
        if (node.nodeName == "Icon" && (node.firstOrNull("UUID") == null || node.firstOrNull("Data") == null) ||
            node.nodeName == "DeletedObject" && (node.firstOrNull("UUID") == null || node.firstOrNull("DeletionTime") == null) ||
            node.nodeName == "Binary" && parent == "Entry" && (node.firstOrNull("Key") == null || node.firstOrNull("Value")?.let { attributes[it]?.get("Ref") } == null)) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName in booleanNodes &&
            node.textValue().lowercase() !in setOf("true", "false", "")) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if ((node.nodeName == "EnableAutoType" || node.nodeName == "EnableSearching") && node.textValue().lowercase() !in setOf("null", "true", "false")) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName == "IconID" && node.textValue().toIntOrNull() !in 0..68) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        children.forEach { audit(it, node.nodeName) }
        attributes.remove(node)
    }
    private val attributes = IdentityHashMap<Node, Map<String, String>>()
    private val nativeIds = mutableSetOf<String>()
    private class Frame(val node: Node, val group: Boolean, val detachedAt: Int?) {
        val text = StringBuilder()
        var hasChildren = false
    }

    private inner class Handler(private val contextBlock: (Meta) -> XmlContext.Decode) : DefaultHandler2() {
        private val stack = ArrayDeque<Frame>()
        private var totalNodes = 0
        private var residentNodes = 0
        var root: Node? = null
        var meta: Meta? = null
        var context: XmlContext.Decode? = null
        val entriesByGroup = IdentityHashMap<Node, MutableList<Entry>>()

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            if (stack.size > 96 || ++totalNodes > MAX_NATIVE_XML_NODES || residentNodes >= MAX_RESIDENT_XML_NODES) {
                failure(KeePassFailureCode.RESOURCE_LIMIT)
            }
            val node = Node(qName)
            if (attrs.length > 0) {
                val values = (0 until attrs.length).associate { attrs.getQName(it) to attrs.getValue(it) }
                values.forEach { (key, value) -> node.attribute(key, value) }
                attributes[node] = values
            }
            val parent = stack.lastOrNull()
            val group = qName == "Group" && (parent?.group == true || stack.size == 2 && parent?.node?.nodeName == "Root")
            // Consume protected values in document order. History stays with its entry.
            // A Root preceding Meta still uses the bounded whole-tree reader.
            val detach = qName == "Entry" && parent?.group == true && context != null
            if (parent == null) root = node else {
                parent.hasChildren = true
                if (!detach) parent.node.addElement(node)
            }
            stack.addLast(Frame(node, group, if (detach) residentNodes else null))
            residentNodes++
        }

        override fun characters(chars: CharArray, start: Int, length: Int) { stack.lastOrNull()?.text?.append(chars, start, length) }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val frame = stack.removeLast()
            val node = frame.node
            if (!frame.hasChildren) {
                if (frame.text.isNotEmpty() || qName == "Key" || qName == "Value") node.text(frame.text.toString())
            } else if (frame.text.isNotBlank()) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
            if (qName == "Meta" && stack.size == 1 && meta == null) {
                audit(node, "KeePassFile")
                auditedMeta = node
                val decoded = invokeXml("MetaKt", "unmarshalMeta", node) as Meta
                meta = decoded
                context = contextBlock(decoded)
            }
            if (frame.detachedAt != null) {
                val decode = checkNotNull(context)
                auditReferences(node, decode.binaries.size)
                audit(node, "Group")
                if (!decode.version.isAtLeast(4, 1)) auditOldVersion(node)
                val entry = invokeXml("EntryKt", "unmarshalEntry", decode, node) as Entry
                entriesByGroup.getOrPut(stack.last().node) { mutableListOf() }.add(restoreTags(entry, node))
                residentNodes = frame.detachedAt
            }
        }
        override fun startDTD(name: String?, publicId: String?, systemId: String?) { throw SAXException("DTD forbidden") }
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource { throw SAXException("Entity forbidden") }
        override fun error(error: org.xml.sax.SAXParseException) { throw error }
        override fun fatalError(error: org.xml.sax.SAXParseException) { throw error }
    }
}
