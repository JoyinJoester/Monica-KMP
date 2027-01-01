package com.monicapass.kmp.extensions

import androidx.compose.runtime.Composable
import kotlinx.serialization.json.Json
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** These are opt-in copies of the SDK examples. Installed copies use the normal catalog and sandbox. */
internal data class IncludedExtension(
    val id: String,
    val name: String,
    val manifestPath: String,
    val scriptPath: String? = null,
    val labels: Map<String, String> = emptyMap(),
) {
    private fun resource(path: String): String = requireNotNull(
        javaClass.getResourceAsStream("/monica/extensions/$path")
    ).bufferedReader().use { it.readText() }

    fun load(): LocalExtension {
        val manifest = Json.decodeFromString<ExtensionManifest>(resource(manifestPath))
        require(manifest.id == id)
        val fields = manifest.fields.map { it.copy(label = labels.getValue(it.id)) }
        return LocalExtension(manifest.copy(name = name, fields = fields), scriptPath?.let(::resource))
            .also { it.validate() }
    }
}

@Composable
internal fun includedExtensions() = listOf(
    IncludedExtension("example.trim", stringResource(Res.string.plugin_trim), "lua54/manifest.json", "lua54/main.lua"),
    IncludedExtension("example.lines", stringResource(Res.string.plugin_unique), "luau/manifest.json", "luau/main.luau"),
    IncludedExtension("example.student", stringResource(Res.string.plugin_student), "student.json", labels = mapOf(
        "school" to stringResource(Res.string.plugin_school),
        "number" to stringResource(Res.string.plugin_student_id),
        "department" to stringResource(Res.string.plugin_department),
        "library" to stringResource(Res.string.plugin_library),
    )),
    IncludedExtension("example.lagoon", "Lagoon", "lagoon.json"),
)
