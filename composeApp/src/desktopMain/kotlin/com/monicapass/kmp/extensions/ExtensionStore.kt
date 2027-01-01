package com.monicapass.kmp.extensions

import com.monicapass.kmp.domain.VaultSecureField
import com.monicapass.kmp.domain.VaultSecureFieldType
import com.monicapass.kmp.providers.StrictVaultJson
import com.monicapass.kmp.ui.WalletPreset
import com.monicapass.kmp.ui.secondary.WalletFaceTemplate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipInputStream

internal const val PACKAGE_LIMIT = 128 * 1024
private const val MANIFEST_LIMIT = 16 * 1024
private const val SCRIPT_LIMIT = 64 * 1024
private const val CATALOG_LIMIT = 4 * 1024 * 1024
private val identifier = Regex("[a-z][a-z0-9_-]*(?:[.][a-z0-9_-]+)*")

internal fun String.isLabel() = length in 1..64 && isNotBlank() && trim() == this &&
    none { it.isISOControl() || it.category == CharCategory.FORMAT || it.code in 0x2028..0x2029 }

@Serializable
internal data class TemplateField(val id: String, val label: String, val type: String = "text", val sensitive: Boolean = false) {
    fun toField(): VaultSecureField {
        require(id.length in 1..48 && identifier.matches(id) && label.isLabel())
        require(type in setOf("text", "boolean") && !(type == "boolean" && sensitive))
        val kind = when {
            sensitive -> VaultSecureFieldType.HIDDEN
            type == "boolean" -> VaultSecureFieldType.BOOLEAN
            else -> VaultSecureFieldType.TEXT
        }
        return VaultSecureField(label, if (type == "boolean") "false" else "", kind)
    }
}

@Serializable
internal data class ToolField(
    val id: String,
    val label: String,
    val type: String = "text",
    val required: Boolean = false,
    val options: List<String> = emptyList(),
) {
    val configurable get() = type != "text"

    fun accepts(value: String): Boolean = when (type) {
        "text" -> !required || value.isNotBlank()
        "boolean" -> value.toBooleanStrictOrNull() != null
        "select", "radio" -> value in options
        "counter" -> value.toIntOrNull()?.let { it in 1..100 && it.toString() == value } == true
        else -> false
    }

    fun validate() {
        require(id.length in 1..48 && identifier.matches(id) && label.isLabel())
        require(!required || type == "text")
        when (type) {
            "text", "boolean", "counter" -> require(options.isEmpty())
            "select", "radio" -> {
                if (type == "radio") require(options.size <= 5)
                require(options.size in 2..16 && options.all { it.isLabel() })
                require(options.distinct().size == options.size)
            }
            else -> error("Unknown form control")
        }
    }

    val initialValue: String get() = when (type) {
        "select", "radio" -> options.first()
        "counter" -> "1"
        "boolean" -> "false"
        else -> ""
    }
}

@Serializable
internal data class WheelTheme(
    val primary: String? = null,
    val secondary: String? = null,
    val tertiary: String? = null,
    val center: String = "flower",
    val cornerRadius: Int = 24,
    val iconSize: Int = 28,
) {
    fun validate() {
        val rgb = Regex("#[a-fA-F0-9]{6}")
        require(listOfNotNull(primary, secondary, tertiary).all(rgb::matches))
        require(center in setOf("flower", "clover", "circle", "burst"))
        require(cornerRadius in 8..36 && iconSize in 24..32)
    }
}

internal data class WheelContent(
    val tools: List<LocalExtension> = emptyList(),
    val theme: WheelTheme = WheelTheme(),
)

@Serializable
internal data class WheelStyle(val label: String, val icon: String = "code", val tone: String = "primary") {
    fun validate() {
        require(label.isLabel() && label.length <= 16)
        require(icon in setOf("code", "edit", "list", "link", "quote", "favorite"))
        require(tone in setOf("primary", "secondary", "tertiary"))
    }
}

@Serializable
internal data class ExtensionManifest(
    val id: String,
    val name: String,
    val version: String,
    val runtime: String,
    val apiVersion: Int = 1,
    val author: String? = null,
    val permissions: List<String> = emptyList(),
    val entry: String? = null,
    val type: String? = null,
    val face: String? = null,
    val fields: List<TemplateField> = emptyList(),
    val form: List<ToolField> = emptyList(),
    val wheel: WheelStyle? = null,
    val wheelTheme: WheelTheme? = null,
) {
    val requestsEntry get() = permissions == listOf("entry.preview")
    val declarative get() = runtime == "declarative"
    fun preset(): WalletPreset {
        require(declarative && type == "wallet.template" && entry == null && form.isEmpty())
        require(fields.size in 1..16 && fields.distinctBy { it.id }.size == fields.size)
        require(fields.distinctBy { it.label.lowercase() }.size == fields.size)
        val design = face ?: "Membership"
        require(WalletFaceTemplate.entries.any { it.name == design })
        return WalletPreset(name, design, fields.map { it.toField() })
    }
}

@Serializable
internal data class LocalExtension(
    val manifest: ExtensionManifest,
    val source: String? = null,
    val enabled: Boolean = true,
    val defaults: Map<String, String> = emptyMap(),
    val allowEntryPicker: Boolean = false,
    val themeApplied: Boolean = false,
) {
    val canRun get() = enabled && (!manifest.requestsEntry || allowEntryPicker)
    fun initialValues() = manifest.form.associate { it.id to (defaults[it.id] ?: it.initialValue) }

    fun validate() = with(manifest) {
        require(apiVersion == 1 && (permissions.isEmpty() || requestsEntry && !declarative))
        wheelTheme?.validate()
        require(!themeApplied || enabled && wheelTheme != null)
        require(!allowEntryPicker || requestsEntry && enabled)
        if (requestsEntry) {
            require(form.size <= 14 && form.none { it.id == "entry.title" || it.id == "entry.host" })
        }
        defaults.forEach { (key, value) ->
            val field = form.single { it.id == key }
            require(field.configurable && field.accepts(value))
        }
        require(id.length in 1..64 && identifier.matches(id) && name.isLabel())
        require(version.matches(Regex("[0-9][a-zA-Z0-9.+_-]{0,31}")) && author?.isLabel() != false)
        if (declarative) {
            require(source == null && wheel == null)
            if (type == "wheel.theme") {
                require(wheelTheme != null && face == null && entry == null && form.isEmpty() && fields.isEmpty())
            } else {
                require(wheelTheme == null)
                preset()
            }
        } else {
            wheel?.validate()
            require(type == null && face == null && fields.isEmpty())
            require(form.size <= 16 && form.distinctBy { it.id }.size == form.size)
            require(form.distinctBy { it.label.lowercase() }.size == form.size)
            form.forEach { it.validate() }
            require(runtime == "lua54" && entry == "main.lua" || runtime == "luau" && entry == "main.luau")
            require(!source.isNullOrBlank() && source.encodeToByteArray().size <= SCRIPT_LIMIT)
            require(source.none { it.code == 0 || it.code == 27 })
        }
        Unit
    }
}

/** No extraction. Only fixed root names can be consumed, irrespective of ZIP size metadata. */
internal fun parseExtension(bytes: ByteArray): LocalExtension {
    require(bytes.size in 1..PACKAGE_LIMIT)
    val files = mutableMapOf<String, String>()
    if (bytes[0] == 'P'.code.toByte()) {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                require(name in setOf("manifest.json", "main.lua", "main.luau") && name !in files && files.size < 2)
                val limit = if (name == "manifest.json") MANIFEST_LIMIT else SCRIPT_LIMIT
                val data = zip.readNBytes(limit + 1)
                require(data.size <= limit)
                files[name] = data.decodeToString(throwOnInvalidSequence = true)
            }
        }
    } else {
        require(bytes.size <= MANIFEST_LIMIT)
        files["manifest.json"] = bytes.decodeToString(throwOnInvalidSequence = true)
    }
    val json = requireNotNull(files.remove("manifest.json")).removePrefix("\uFEFF")
    val manifest = Json.decodeFromJsonElement<ExtensionManifest>(StrictVaultJson.parseObject(json, MANIFEST_LIMIT))
    val script = manifest.entry?.let { files.remove(it) }
    require(files.isEmpty())
    return LocalExtension(manifest, script).also { it.validate() }
}

/** Shared by the settings pane and wallet in the exclusive desktop workspace. */
internal class ExtensionStore(directory: File) {
    private val catalog = directory.toPath().resolve("extensions-v1.json")

    @Synchronized
    fun read(): List<LocalExtension> {
        if (Files.notExists(catalog, NOFOLLOW_LINKS)) return emptyList()
        require(Files.isRegularFile(catalog, NOFOLLOW_LINKS))
        val bytes = Files.newInputStream(catalog, NOFOLLOW_LINKS).use { it.readNBytes(CATALOG_LIMIT + 1) }
        require(bytes.size <= CATALOG_LIMIT)
        val items = Json.decodeFromString<List<LocalExtension>>(bytes.decodeToString(throwOnInvalidSequence = true))
        require(items.size <= 64 && items.distinctBy { it.manifest.id }.size == items.size)
        require(items.count { it.themeApplied } <= 1)
        items.forEach { it.validate() }
        return items
    }

    // Serialize read-modify-replace across store instances in the same desktop process.
    private companion object {
        val writer = Any()
    }

    fun update(previous: LocalExtension?, next: LocalExtension?): List<LocalExtension> = synchronized(writer) {
        val id = (previous ?: requireNotNull(next)).manifest.id
        next?.validate()
        if (next != null && (previous == null || previous.manifest != next.manifest || previous.source != next.source)) {
            require(!next.allowEntryPicker && next.defaults.isEmpty() && !next.themeApplied)
        }
        require(next == null || next.manifest.id == id)
        val items = read().toMutableList()
        val index = items.indexOfFirst { it.manifest.id == id }
        check(items.getOrNull(index) == previous)
        // Persist selection and deselection in the same atomic catalog replacement.
        if (next?.themeApplied == true) {
            val active = items.indexOfFirst { it.themeApplied }
            if (active >= 0 && active != index) items[active] = items[active].copy(themeApplied = false)
        }
        when {
            next == null -> items.removeAt(index)
            index < 0 -> items.add(next)
            else -> items[index] = next
        }
        require(items.size <= 64)
        val bytes = Json.encodeToString(items).encodeToByteArray()
        require(bytes.size <= CATALOG_LIMIT)
        Files.createDirectories(catalog.parent)
        val pending = Files.createTempFile(catalog.parent, "extensions-", ".tmp")
        try {
            Files.write(pending, bytes)
            Files.move(pending, catalog, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(pending)
        }
        items
    }
}
