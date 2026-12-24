package dev.ponecode.app

import org.json.JSONException
import org.json.JSONObject

data class ImportedConfig(
    val info: JSONObject,
    val model: String?,
    val agent: String?,
    val apiKey: String?,
    val apiKeyProvider: String?,
    val normalized: String,
)

data class ProviderKey(val providerID: String, val apiKey: String)

object ConfigImporter {
    fun parseObject(text: String): JSONObject {
        val stripped = stripTrailingCommas(stripComments(text.removePrefix("\uFEFF")))
        if (stripped.isBlank()) throw IllegalArgumentException("File JSON kosong")
        return try {
            JSONObject(stripped)
        } catch (error: JSONException) {
            throw IllegalArgumentException("Isi file harus berupa objek JSON yang valid: ${error.message}", error)
        }
    }

    fun parse(text: String): ImportedConfig {
        val info = parseObject(text)
        val model = extractModel(info)
        val providerID = model?.let { ModelRef.parse(it).providerID }
        val selectedKey = selectProviderKey(info, providerID)
        return ImportedConfig(
            info = info,
            model = model,
            agent = extractAgent(info),
            apiKey = selectedKey?.apiKey,
            apiKeyProvider = selectedKey?.providerID,
            normalized = info.toString(2),
        )
    }

    fun extractProviderKey(info: JSONObject, providerID: String): String? {
        val provider = providerID.trim()
        if (provider.isEmpty()) return null
        return readProviderKey(info, provider)
    }

    fun extractSingleProviderKey(info: JSONObject): ProviderKey? {
        val found = ArrayList<ProviderKey>()
        for (providerID in providerIDs(info)) {
            val key = readProviderKey(info, providerID) ?: continue
            found.add(ProviderKey(providerID, key))
        }
        return if (found.size == 1) found[0] else null
    }

    fun withProviderKey(info: JSONObject, providerID: String, apiKey: String): JSONObject {
        val provider = providerID.trim()
        if (provider.isEmpty() || provider.contains('/') || provider.contains('#')) {
            throw IllegalArgumentException("providerID tidak valid")
        }
        val normalizedKey = apiKey.trim()
        val copy = JSONObject(info.toString())
        val nativeSettings = copy.optJSONObject("providers")
            ?.optJSONObject(provider)
            ?.optJSONObject("settings")
        val legacyOptions = copy.optJSONObject("provider")
            ?.optJSONObject(provider)
            ?.optJSONObject("options")

        if (normalizedKey.isEmpty()) {
            nativeSettings?.remove("apiKey")
            legacyOptions?.remove("apiKey")
            return copy
        }

        var written = false
        if (nativeSettings != null) {
            nativeSettings.put("apiKey", normalizedKey)
            written = true
        }
        if (legacyOptions != null) {
            legacyOptions.put("apiKey", normalizedKey)
            written = true
        }
        if (!written) {
            if (copy.optJSONObject("providers") != null) {
                val providers = copy.getJSONObject("providers")
                val entry = providers.optJSONObject(provider) ?: JSONObject().also { providers.put(provider, it) }
                val settings = entry.optJSONObject("settings") ?: JSONObject().also { entry.put("settings", it) }
                settings.put("apiKey", normalizedKey)
            } else {
                val providers = copy.optJSONObject("provider") ?: JSONObject().also { copy.put("provider", it) }
                val entry = providers.optJSONObject(provider) ?: JSONObject().also { providers.put(provider, it) }
                val options = entry.optJSONObject("options") ?: JSONObject().also { entry.put("options", it) }
                options.put("apiKey", normalizedKey)
            }
        }
        return copy
    }

    private fun selectProviderKey(info: JSONObject, providerID: String?): ProviderKey? {
        if (providerID != null) {
            val key = readProviderKey(info, providerID) ?: return null
            return ProviderKey(providerID, key)
        }
        return extractSingleProviderKey(info)
    }

    private fun providerIDs(info: JSONObject): LinkedHashSet<String> {
        val ids = LinkedHashSet<String>()
        info.optJSONObject("providers")?.keys()?.forEach { if (it.isNotBlank()) ids.add(it) }
        info.optJSONObject("provider")?.keys()?.forEach { if (it.isNotBlank()) ids.add(it) }
        return ids
    }

    private fun readProviderKey(info: JSONObject, providerID: String): String? {
        val nativeSettings = info.optJSONObject("providers")
            ?.optJSONObject(providerID)
            ?.optJSONObject("settings")
        stringField(nativeSettings, "apiKey")?.let { return it }
        val legacyOptions = info.optJSONObject("provider")
            ?.optJSONObject(providerID)
            ?.optJSONObject("options")
        return stringField(legacyOptions, "apiKey")
    }

    private fun stringField(source: JSONObject?, key: String): String? {
        if (source == null || !source.has(key) || source.isNull(key)) return null
        val value = source.opt(key) as? String ?: return null
        return value.trim().ifEmpty { null }
    }

    private fun extractModel(info: JSONObject): String? {
        if (!info.has("model") || info.isNull("model")) return null
        return when (val value = info.get("model")) {
            is String -> {
                val trimmed = value.trim()
                if (trimmed.isEmpty()) throw IllegalArgumentException("model di JSON tidak boleh kosong")
                try {
                    ModelRef.parse(trimmed).wireRef
                } catch (error: IllegalArgumentException) {
                    throw IllegalArgumentException("model di JSON harus berbentuk provider/model", error)
                }
            }
            is JSONObject -> {
                val provider = value.optString("providerID").trim()
                val modelID = value.optString("model").trim().ifEmpty { value.optString("id").trim() }
                if (provider.isEmpty() || modelID.isEmpty()) {
                    throw IllegalArgumentException("model di JSON harus berisi providerID dan model")
                }
                if (provider.contains('/') || provider.contains('#')) {
                    throw IllegalArgumentException("providerID di JSON tidak valid")
                }
                if (modelID.contains('#')) {
                    throw IllegalArgumentException("model di JSON tidak valid")
                }
                val rawVariant = value.opt("variant")
                val variant = when (rawVariant) {
                    null, JSONObject.NULL -> null
                    is String -> {
                        val trimmed = rawVariant.trim()
                        if (trimmed.isEmpty()) {
                            throw IllegalArgumentException("variant di JSON tidak boleh kosong")
                        }
                        if (trimmed.contains('#')) {
                            throw IllegalArgumentException("variant di JSON tidak valid")
                        }
                        trimmed
                    }
                    else -> throw IllegalArgumentException("variant di JSON harus berupa teks")
                }
                try {
                    ModelRef.parse(buildString {
                        append(provider)
                        append('/')
                        append(modelID)
                        if (variant != null) {
                            append('#')
                            append(variant)
                        }
                    }).wireRef
                } catch (error: IllegalArgumentException) {
                    throw IllegalArgumentException("model di JSON tidak valid", error)
                }
            }
            else -> throw IllegalArgumentException("model di JSON harus berupa teks atau objek")
        }
    }

    private fun extractAgent(info: JSONObject): String? {
        if (!info.has("default_agent") || info.isNull("default_agent")) return null
        val value = info.get("default_agent")
        if (value !is String) throw IllegalArgumentException("default_agent di JSON harus berupa teks")
        return value.trim().ifEmpty { null }
    }

    private fun stripComments(text: String): String {
        val out = StringBuilder(text.length)
        var index = 0
        var inString = false
        while (index < text.length) {
            val ch = text[index]
            if (inString) {
                out.append(ch)
                if (ch == '\\' && index + 1 < text.length) {
                    out.append(text[index + 1])
                    index += 2
                    continue
                }
                if (ch == '"') inString = false
                index++
                continue
            }
            if (ch == '"') {
                inString = true
                out.append(ch)
                index++
                continue
            }
            if (ch == '/' && index + 1 < text.length && text[index + 1] == '/') {
                index += 2
                while (index < text.length && text[index] != '\n' && text[index] != '\r') index++
                continue
            }
            if (ch == '/' && index + 1 < text.length && text[index + 1] == '*') {
                val end = text.indexOf("*/", index + 2)
                if (end == -1) throw IllegalArgumentException("Komentar blok di JSON tidak ditutup")
                out.append(' ')
                index = end + 2
                continue
            }
            out.append(ch)
            index++
        }
        return out.toString()
    }

    private fun stripTrailingCommas(text: String): String {
        val out = StringBuilder(text.length)
        var index = 0
        var inString = false
        while (index < text.length) {
            val ch = text[index]
            if (inString) {
                out.append(ch)
                if (ch == '\\' && index + 1 < text.length) {
                    out.append(text[index + 1])
                    index += 2
                    continue
                }
                if (ch == '"') inString = false
                index++
                continue
            }
            if (ch == '"') {
                inString = true
                out.append(ch)
                index++
                continue
            }
            if (ch == ',') {
                var next = index + 1
                while (next < text.length && text[next].isWhitespace()) next++
                if (next < text.length && (text[next] == '}' || text[next] == ']')) {
                    index++
                    continue
                }
            }
            out.append(ch)
            index++
        }
        return out.toString()
    }
}
