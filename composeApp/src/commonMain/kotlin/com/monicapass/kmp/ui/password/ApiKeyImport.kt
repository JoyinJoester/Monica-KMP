package com.monicapass.kmp.ui.password

import androidx.compose.runtime.staticCompositionLocalOf
import java.net.URI
import java.net.URLEncoder

internal val LocalApiKeyLauncher = staticCompositionLocalOf<((URI) -> Boolean)?> { null }

internal enum class ApiKeyTarget(val label: String, val prefix: String) {
    CC_SWITCH("CC Switch", "ccswitch://v1/import"),
    MAGPIE("Magpie", "magpie://import"),
}

internal enum class ModelProtocol(val ccApp: String?, val magpieField: String, val label: String) {
    RESPONSES("codex", "responses", "OpenAI Responses"),
    CHAT(null, "chat", "Chat Completions"),
    ANTHROPIC("claude", "anthropic", "Anthropic"),
    GEMINI("gemini", "gemini", "Gemini"),
}

internal fun suggestedProtocol(target: ApiKeyTarget, url: String, name: String): ModelProtocol {
    val address = url.trim().lowercase().trimEnd('/')
    return when {
        address.endsWith("/messages") -> ModelProtocol.ANTHROPIC
        address.endsWith("/responses") -> ModelProtocol.RESPONSES
        address.endsWith("/chat/completions") && target == ApiKeyTarget.MAGPIE -> ModelProtocol.CHAT
        "anthropic" in address -> ModelProtocol.ANTHROPIC
        "generativelanguage.googleapis.com" in address || "/v1beta" in address -> ModelProtocol.GEMINI
        name.contains("claude", true) || name.contains("anthropic", true) -> ModelProtocol.ANTHROPIC
        name.contains("gemini", true) -> ModelProtocol.GEMINI
        else -> ModelProtocol.RESPONSES
    }
}

// Only suggest an address. The editable value shown at confirmation is the one handed off.
internal fun suggestedApiBase(url: String, target: ApiKeyTarget, protocol: ModelProtocol): String {
    val input = url.trim().trimEnd('/')
    if (!validApiBase(input)) return ""
    val uri = URI(input)
    val path = when {
        uri.rawPath.endsWith(":generateContent") || uri.rawPath.endsWith(":streamGenerateContent") ->
            uri.rawPath.substringBeforeLast("/models/")
        else -> uri.rawPath.removeSuffix("/chat/completions").removeSuffix("/responses").removeSuffix("/messages")
    }
    val base = when (protocol) {
        ModelProtocol.ANTHROPIC -> path.removeSuffix("/v1")
        ModelProtocol.GEMINI -> if (target == ApiKeyTarget.CC_SWITCH) path.removeSuffix("/v1beta") else path.ifBlank { "/v1beta" }
        else -> path.ifBlank { "/v1" }
    }
    return "${uri.scheme}://${uri.rawAuthority}$base"
}

internal fun validApiBase(address: String): Boolean {
    // CC Switch treats commas as additional endpoints. Never pass a second destination.
    if (address.length !in 1..2048 || address.any { it == ',' || it == '%' || it.code !in 33..126 }) return false
    val uri = runCatching { URI(address) }.getOrNull() ?: return false
    val host = uri.host?.lowercase() ?: return false
    val local = host == "localhost" || host == "127.0.0.1" || host == "[::1]"
    return (uri.scheme.equals("https", true) || (local && uri.scheme.equals("http", true))) &&
        uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
        !uri.rawAuthority.endsWith(':') && (uri.port == -1 || uri.port in 1..65535) && uri.normalize() == uri
}

internal fun apiImportUri(
    target: ApiKeyTarget, protocol: ModelProtocol, name: String, address: String, model: String, secret: String,
): URI {
    require(validApiBase(address) && name.isNotBlank() && name.none(Char::isISOControl))
    require(secret.isNotBlank() && secret.none(Char::isISOControl) && model.none(Char::isISOControl))
    val fields = linkedMapOf("name" to name)
    when (target) {
        ApiKeyTarget.CC_SWITCH -> {
            fields["resource"] = "provider"
            fields["app"] = requireNotNull(protocol.ccApp)
            fields["endpoint"] = address
            fields["apiKey"] = secret
            if (model.isNotBlank()) fields["model"] = model
        }
        ApiKeyTarget.MAGPIE -> {
            fields[protocol.magpieField] = address
            fields["key"] = secret
            if (model.isNotBlank()) fields["models"] = model
        }
    }
    val query = fields.entries.joinToString("&") { (field, value) ->
        field + "=" + URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
    return URI(target.prefix + "?" + query)
}
