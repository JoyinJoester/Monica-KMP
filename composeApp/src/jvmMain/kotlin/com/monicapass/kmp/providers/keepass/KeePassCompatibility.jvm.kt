package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.format.BaseCiphers
import app.keemobile.kotpass.cryptography.format.CipherProvider
import app.keemobile.kotpass.cryptography.format.TwofishCipher
import app.keemobile.kotpass.models.*
import app.keemobile.kotpass.xml.DefaultXmlContentParser
import app.keemobile.kotpass.xml.XmlContentParser
import org.redundent.kotlin.xml.Node
import org.redundent.kotlin.xml.TextElement
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

internal const val MAX_NATIVE_BYTES = 64 * 1024 * 1024
internal const val MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024
internal fun failure(code: KeePassFailureCode): Nothing = throw KeePassProviderException(code)
internal fun InputStream.readLimited(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        if (output.size().toLong() + count > limit) failure(KeePassFailureCode.RESOURCE_LIMIT)
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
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
        if (bytes.size !in 12..MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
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
            auditBlocks(cursor, false)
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
                        c.bytes(startBytes)
                        auditBlocks(c, true)
                    } else plain
                    val expanded = if (compressed) GZIPInputStream(payload.inputStream()).use { it.readLimited(MAX_NATIVE_BYTES) }
                        else payload
                    if (major == 4) auditInnerHeader(expanded)
                    if (expanded !== payload) expanded.fill(0)
                    if (payload !== plain) payload.fill(0)
                    return plain
                } catch (error: Throwable) {
                    plain.fill(0)
                    throw error
                }
            }
        }
    }
    private fun auditInnerHeader(data: ByteArray) {
        val c = Cursor(data)
        val ids = mutableSetOf<Int>()
        val binaryHashes = mutableSetOf<String>()
        while (true) {
            val id = c.byte()
            val item = c.bytes(c.int())
            if (id != 3 && !ids.add(id)) failure(KeePassFailureCode.INVALID_FORMAT)
            when (id) {
                0 -> { if (item.isNotEmpty()) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER; return }
                1 -> if (item.size != 4) failure(KeePassFailureCode.INVALID_FORMAT)
                2 -> if (item.size !in 1..128) failure(KeePassFailureCode.RESOURCE_LIMIT)
                3 -> {
                    if (item.isEmpty()) failure(KeePassFailureCode.INVALID_FORMAT)
                    if (item[0].toInt() !in 0..1) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(item.copyOfRange(1, item.size)).joinToString("") { "%02x".format(it) }
                    if (!binaryHashes.add(hash)) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
                }
                else -> failure(KeePassFailureCode.INVALID_FORMAT)
            }
        }
    }
    private fun auditBlocks(c: Cursor, v3: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            if (v3) c.int()
            c.bytes(32)
            val size = c.int()
            if (size == 0) break
            out.write(c.bytes(size))
        }
        if (c.remaining != 0) reasons += KeePassReadOnlyReason.UNSUPPORTED_HEADER
        return out.toByteArray()
    }
}

private class Cursor(private val bytes: ByteArray) {
    private var offset = 0
    val remaining get() = bytes.size - offset
    fun bytes(size: Int): ByteArray {
        if (size < 0 || size > remaining || size > MAX_NATIVE_BYTES) failure(KeePassFailureCode.INVALID_FORMAT)
        return bytes.copyOfRange(offset, offset + size).also { offset += size }
    }
    fun byte() = bytes(1)[0].toInt() and 0xff
    fun short() = ByteBuffer.wrap(bytes(2)).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff
    fun int() = ByteBuffer.wrap(bytes(4)).order(ByteOrder.LITTLE_ENDIAN).int
    fun ulong() = ByteBuffer.wrap(bytes(8)).order(ByteOrder.LITTLE_ENDIAN).long.toULong()
}

/** Mirrors Android's whitespace/CR/tag fixes, with a strict native preservation write gate. */
internal class NativeKeePassXmlParser(val reasons: MutableSet<KeePassReadOnlyReason>) : XmlContentParser {
    override fun unmarshalContent(xmlData: ByteArray, contextBlock: (Meta) -> XmlContext.Decode) =
        xmlData.inputStream().use { unmarshalContent(it, contextBlock) }
    override fun unmarshalContent(source: InputStream, contextBlock: (Meta) -> XmlContext.Decode): DatabaseContent {
        val handler = Handler()
        val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.entityResolver = handler
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        val bytes = source.readLimited(MAX_NATIVE_BYTES)
        val root = try {
            reader.parse(InputSource(bytes.inputStream()))
            handler.root ?: failure(KeePassFailureCode.INVALID_FORMAT)
        } finally { bytes.fill(0) }
        audit(root, null)
        if (root.nodeName != "KeePassFile") failure(KeePassFailureCode.INVALID_FORMAT)
        val metaNode = root.firstOrNull("Meta") ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val meta = invokeReader("MetaKt", "unmarshalMeta", metaNode) as Meta
        val context = contextBlock(meta)
        auditReferences(root, context.binaries.size)
        if (!context.version.isAtLeast(4, 1)) auditOldVersion(root)
        val rootNode = root.firstOrNull("Root") ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val groupNode = rootNode.firstOrNull("Group") ?: failure(KeePassFailureCode.INVALID_FORMAT)
        val group = invokeReader("GroupKt", "unmarshalGroup", context, groupNode) as Group
        val deleted = rootNode.firstOrNull("DeletedObjects")?.nodes().orEmpty().mapNotNull {
            invokeReader("DeletedObjectKt", "unmarshalDeletedObject", it) as DeletedObject?
        }
        return DatabaseContent(meta, restoreTags(group, groupNode), deleted)
    }
    override fun marshalContent(context: XmlContext.Encode, content: DatabaseContent, pretty: Boolean): String {
        val xml = DefaultXmlContentParser.marshalContent(context, content, pretty = true)
        val index = xml.indexOf("<KeePassFile>")
        if (index < 0) failure(KeePassFailureCode.INVALID_FORMAT)
        return xml.substring(0, index) + xml.substring(index).replace("\r", "&#13;")
    }
    private fun invokeReader(owner: String, name: String, vararg args: Any): Any? {
        val method = Class.forName("app.keemobile.kotpass.xml.$owner").methods.single { it.name == name }
        return try { method.invoke(null, *args) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
    }
    private fun Node.nodes() = children.filterIsInstance<Node>()
    private fun Node.textValue() = children.filterIsInstance<TextElement>().joinToString("") { it.text }
    private fun Node.tags() = firstOrNull("Tags")?.textValue()?.split(',', ';')?.map(String::trim)?.filter(String::isNotEmpty)?.distinct().orEmpty()
    private fun restoreTags(group: Group, node: Node): Group = group.copy(
        tags = node.tags(),
        groups = group.groups.zip(node.nodes().filter { it.nodeName == "Group" }) { g, n -> restoreTags(g, n) },
        entries = group.entries.zip(node.nodes().filter { it.nodeName == "Entry" }) { e, n -> restoreTags(e, n) },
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
        if (node.nodeName in setOf("PreviousParentGroup", "QualityCheck")) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName == "Group" && node.firstOrNull("Tags")?.textValue()?.isNotBlank() == true) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName in setOf("Item", "Icon") && node.firstOrNull("LastModificationTime") != null) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        node.nodes().forEach(::auditOldVersion)
    }
    private fun auditReferences(node: Node, count: Int) {
        if (node.nodeName == "Entry") node.nodes().filter { it.nodeName == "Binary" }.forEach { binary ->
            val ref = binary.firstOrNull("Value")?.let { attributes[it]?.get("Ref") }?.toIntOrNull()
            if (ref == null || ref !in 0 until count) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        node.nodes().forEach { auditReferences(it, count) }
    }
    private fun audit(node: Node, parent: String?) {
        val children = node.nodes()
        val allowed = when (node.nodeName) {
            "KeePassFile" -> setOf("Meta", "Root")
            "Root" -> setOf("Group", "DeletedObjects")
            "Meta" -> setOf("Generator", "HeaderHash", "SettingsChanged", "DatabaseName", "DatabaseNameChanged", "DatabaseDescription", "DatabaseDescriptionChanged", "DefaultUserName", "DefaultUserNameChanged", "MaintenanceHistoryDays", "Color", "MasterKeyChanged", "MasterKeyChangeRec", "MasterKeyChangeForce", "RecycleBinEnabled", "RecycleBinUUID", "RecycleBinChanged", "EntryTemplatesGroup", "EntryTemplatesGroupChanged", "HistoryMaxItems", "HistoryMaxSize", "LastSelectedGroup", "LastTopVisibleGroup", "MemoryProtection", "Binaries", "CustomIcons", "CustomData")
            "Group" -> setOf("UUID", "Name", "Notes", "IconID", "CustomIconUUID", "Times", "IsExpanded", "DefaultAutoTypeSequence", "EnableAutoType", "EnableSearching", "LastTopVisibleEntry", "PreviousParentGroup", "Tags", "Group", "Entry", "CustomData")
            "Entry" -> setOf("UUID", "IconID", "CustomIconUUID", "ForegroundColor", "BackgroundColor", "OverrideURL", "Times", "AutoType", "String", "Tags", "Binary", "History", "CustomData", "PreviousParentGroup", "QualityCheck")
            "Times" -> setOf("CreationTime", "LastModificationTime", "LastAccessTime", "ExpiryTime", "Expires", "UsageCount", "LocationChanged")
            "MemoryProtection" -> setOf("ProtectTitle", "ProtectUserName", "ProtectPassword", "ProtectURL", "ProtectNotes")
            "AutoType" -> setOf("Enabled", "DataTransferObfuscation", "DefaultSequence", "Association")
            "Association" -> setOf("Window", "KeystrokeSequence")
            "History" -> setOf("Entry")
            "String" -> setOf("Key", "Value")
            "Binary" -> if (parent == "Entry") setOf("Key", "Value") else emptySet()
            "Binaries" -> setOf("Binary")
            "CustomIcons" -> setOf("Icon")
            "Icon" -> setOf("UUID", "Data", "Name", "LastModificationTime")
            "CustomData" -> setOf("Item")
            "Item" -> setOf("Key", "Value", "LastModificationTime")
            "DeletedObjects" -> setOf("DeletedObject")
            "DeletedObject" -> setOf("UUID", "DeletionTime")
            else -> emptySet()
        }
        if (children.any { it.nodeName !in allowed }) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        val repeated = when (node.nodeName) {
            "Group" -> setOf("Group", "Entry")
            "Entry" -> setOf("String", "Binary")
            "History" -> setOf("Entry")
            "AutoType" -> setOf("Association")
            "CustomData" -> setOf("Item")
            "CustomIcons" -> setOf("Icon")
            "DeletedObjects" -> setOf("DeletedObject")
            "Binaries" -> setOf("Binary")
            else -> emptySet()
        }
        if (children.groupBy { it.nodeName }.any { (key, values) -> key !in repeated && values.size > 1 }) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        val attrAllowed = when {
            node.nodeName == "Value" && parent == "String" -> setOf("Protected")
            node.nodeName == "Value" && parent == "Binary" -> setOf("Ref")
            node.nodeName == "Binary" && parent == "Binaries" -> setOf("ID", "Compressed", "Protected")
            else -> emptySet()
        }
        // Attributes are recorded independently, so unknown native extensions cannot disappear.
        if (attributes[node]?.keys?.any { it !in attrAllowed } == true) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName in setOf("Entry", "CustomData")) {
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
        if (node.nodeName in setOf("Enabled", "Expires", "IsExpanded", "QualityCheck", "RecycleBinEnabled", "ProtectTitle", "ProtectUserName", "ProtectPassword", "ProtectURL", "ProtectNotes") &&
            node.textValue().lowercase() !in setOf("true", "false", "")) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName in setOf("EnableAutoType", "EnableSearching") && node.textValue().lowercase() !in setOf("null", "true", "false")) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        if (node.nodeName == "IconID" && node.textValue().toIntOrNull() !in 0..68) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        children.forEach { audit(it, node.nodeName) }
    }
    private val attributes = java.util.IdentityHashMap<Node, Map<String, String>>()
    private val nativeIds = mutableSetOf<String>()
    private data class Frame(val node: Node, val text: StringBuilder = StringBuilder())
    private inner class Handler : DefaultHandler2() {
        private val stack = ArrayDeque<Frame>()
        private var nodes = 0
        var root: Node? = null
        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            if (stack.size > 96 || ++nodes > 500_000) failure(KeePassFailureCode.RESOURCE_LIMIT)
            val node = Node(qName)
            val values = (0 until attrs.length).associate { attrs.getQName(it) to attrs.getValue(it) }
            values.forEach { (key, value) -> node.attribute(key, value) }
            attributes[node] = values
            if (stack.isEmpty()) root = node else stack.last().node.addElement(node)
            stack.addLast(Frame(node))
        }
        override fun characters(chars: CharArray, start: Int, length: Int) { stack.lastOrNull()?.text?.append(chars, start, length) }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val frame = stack.removeLast()
            if (frame.node.nodes().isEmpty()) {
                if (frame.text.isNotEmpty() || frame.node.nodeName in setOf("Key", "Value")) frame.node.text(frame.text.toString())
            } else if (frame.text.isNotBlank()) reasons += KeePassReadOnlyReason.UNSUPPORTED_XML
        }
        override fun startDTD(name: String?, publicId: String?, systemId: String?) { throw SAXException("DTD forbidden") }
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource { throw SAXException("Entity forbidden") }
        override fun error(error: org.xml.sax.SAXParseException) { throw error }
        override fun fatalError(error: org.xml.sax.SAXParseException) { throw error }
    }
}
