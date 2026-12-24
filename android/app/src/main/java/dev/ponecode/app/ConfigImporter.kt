package dev.ponecode.app

import org.json.JSONException
import org.json.JSONObject

data class ImportedConfig(
    val info: JSONObject,
    val model: String?,
    val agent: String?,
    val normalized: String,
)

object ConfigImporter {
    fun parse(text: String): ImportedConfig {
        val stripped = stripTrailingCommas(stripComments(text.removePrefix("\uFEFF")))
        if (stripped.isBlank()) throw IllegalArgumentException("File JSON kosong")
        val info = try {
            JSONObject(stripped)
        } catch (error: JSONException) {
            throw IllegalArgumentException("Isi file harus berupa objek JSON yang valid: ${error.message}", error)
        }
        return ImportedConfig(
            info = info,
            model = extractModel(info),
            agent = extractAgent(info),
            normalized = info.toString(2),
        )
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
