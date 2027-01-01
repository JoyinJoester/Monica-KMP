package com.monicapass.kmp.extensions

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

/** A dialog or settings page owns its jobs. Only publish the list returned by a successful write. */
internal class ExtensionCatalog(
    private val store: ExtensionStore,
    private val runner: ScriptRunner,
    private val scope: CoroutineScope,
) {
    var items by mutableStateOf<List<LocalExtension>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<StringResource?>(null)
        private set
    var runtimes by mutableStateOf(emptySet<String>())
        private set
    val ready get() = items != null && !busy

    fun supports(manifest: ExtensionManifest) = manifest.declarative || manifest.runtime in runtimes

    fun perform(error: StringResource, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problem = error
            } finally {
                busy = false
            }
        }
    }

    fun reload() = perform(Res.string.plugin_read_failed) {
        items = null
        runtimes = withContext(Dispatchers.IO) { runner.availableRuntimes() }
        items = withContext(Dispatchers.IO) { store.read() }
    }

    fun update(previous: LocalExtension?, next: LocalExtension?, saved: () -> Unit = {}) =
        perform(Res.string.plugin_save_failed) {
            items = withContext(Dispatchers.IO) { store.update(previous, next) }
            saved()
        }
}

@Composable
internal fun rememberExtensionCatalog(store: ExtensionStore, runner: ScriptRunner): ExtensionCatalog {
    val scope = rememberCoroutineScope()
    val catalog = remember(store, runner) { ExtensionCatalog(store, runner, scope) }
    LaunchedEffect(catalog) { catalog.reload() }
    return catalog
}

internal fun List<LocalExtension>.wheelTools(runtimes: Set<String>) =
    filter { it.canRun && it.manifest.wheel != null && it.manifest.runtime in runtimes }.take(3)

internal fun LocalExtension.matches(keyword: String): Boolean = with(manifest) {
    name.contains(keyword, ignoreCase = true) || id.contains(keyword, ignoreCase = true) ||
        author?.contains(keyword, ignoreCase = true) == true || runtime.contains(keyword, ignoreCase = true) ||
        wheel?.label?.contains(keyword, ignoreCase = true) == true
}

internal val ExtensionManifest.engineName: String get() = if (runtime == "lua54") "Lua 5.4" else "Luau"
