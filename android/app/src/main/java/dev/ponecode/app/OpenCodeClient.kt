package dev.ponecode.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class OpenCodeClient(private val port: Int, private val password: String) {
    data class ChatMessage(val id: String, val role: String, val text: String, val error: String? = null)

    data class Batch(val messages: List<ChatMessage>, val done: Boolean, val error: String?)

    data class ModelOption(val ref: String, val name: String, val providerID: String)

    data class AgentOption(val id: String, val name: String, val description: String, val mode: String)

    private val baseUrl = "http://127.0.0.1:$port"

    fun isReady(): Boolean {
        val (code, _) = request("GET", "/api/info", null, 2000)
        return code == 200
    }

    fun fetchModels(): List<ModelOption> {
        val (code, body) = request("GET", "/api/model", null, 15000)
        if (code !in 200..299) throw IOException(errorMessage(code, body))
        val array = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val models = LinkedHashMap<String, ModelOption>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            if (item.has("enabled") && !item.optBoolean("enabled", true)) continue
            val id = item.optString("id").trim()
            val providerID = item.optString("providerID").trim()
            if (id.isEmpty() || providerID.isEmpty()) continue
            val name = item.optString("name").trim().ifEmpty { id }
            val ref = "$providerID/$id"
            if (!models.containsKey(ref)) models[ref] = ModelOption(ref, name, providerID)
        }
        return models.values.toList()
    }

    fun fetchAgents(): List<AgentOption> {
        val (code, body) = request("GET", "/api/agent", null, 15000)
        if (code !in 200..299) throw IOException(errorMessage(code, body))
        val array = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val agents = ArrayList<AgentOption>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            if (item.optBoolean("hidden", false)) continue
            val id = item.optString("id").trim()
            val mode = item.optString("mode").trim()
            if (id.isEmpty() || (mode != "primary" && mode != "all")) continue
            val name = item.optString("name").trim().ifEmpty { id }
            agents.add(AgentOption(id, name, item.optString("description").trim(), mode))
        }
        return agents.sortedWith(
            compareBy<AgentOption>({ if (it.mode == "primary") 0 else 1 }, { it.name.lowercase() }, { it.id }),
        )
    }

    fun createSession(modelRef: String?, agentId: String?): String {
        val payload = JSONObject().put("title", "Ponecode")
        if (!modelRef.isNullOrBlank()) {
            val parsed = ModelRef.parse(modelRef)
            val model = JSONObject().put("providerID", parsed.providerID).put("id", parsed.id)
            if (parsed.variant != null) model.put("variant", parsed.variant)
            payload.put("model", model)
        }
        if (!agentId.isNullOrBlank()) payload.put("agent", agentId.trim())
        val (code, body) = request("POST", "/api/session", payload.toString())
        if (code !in 200..299) throw IOException(errorMessage(code, body))
        val data = JSONObject(body).optJSONObject("data")
        return data?.optString("id")?.takeIf { it.isNotBlank() }
            ?: throw IOException("Server tidak mengembalikan id sesi")
    }

    fun prompt(sessionId: String, text: String) {
        val payload = JSONObject().put("text", text)
        val (code, body) = request("POST", "/api/session/${encode(sessionId)}/prompt", payload.toString(), 30000)
        if (code !in 200..299) throw IOException(errorMessage(code, body))
    }

    fun fetchMessages(sessionId: String): Batch {
        val (code, body) = request("GET", "/api/session/${encode(sessionId)}/message?limit=200&order=asc", null, 15000)
        if (code !in 200..299) throw IOException(errorMessage(code, body))
        val array = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val messages = ArrayList<ChatMessage>()
        var done = false
        var error: String? = null
        var lastType = ""
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val type = item.optString("type")
            lastType = type
            val id = item.optString("id").ifBlank { "msg-$index" }
            when (type) {
                "user" -> {
                    val text = item.optString("text")
                    if (text.isNotBlank()) messages.add(ChatMessage(id, "user", text))
                }
                "assistant" -> {
                    val content = item.optJSONArray("content")
                    val parts = ArrayList<String>()
                    if (content != null) {
                        for (partIndex in 0 until content.length()) {
                            val part = content.optJSONObject(partIndex) ?: continue
                            if (part.optString("type") == "text") {
                                val partText = part.optString("text")
                                if (partText.isNotBlank()) parts.add(partText)
                            }
                        }
                    }
                    val messageError = errorText(item.opt("error"))
                    messages.add(ChatMessage(id, "assistant", parts.joinToString("\n\n"), messageError))
                    if (messageError != null) error = messageError
                }
                "idle" -> {
                    done = true
                    val outcome = item.optString("outcome")
                    val idleError = errorText(item.opt("error"))
                    if (outcome == "failed" || outcome == "interrupted") {
                        error = idleError ?: if (outcome == "failed") "sesi gagal" else "sesi dihentikan"
                    }
                }
            }
        }
        val finalDone = done && lastType == "idle"
        return Batch(messages, finalDone, if (finalDone) error else null)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun errorText(value: Any?): String? {
        if (value == null || value == JSONObject.NULL) return null
        if (value is JSONObject) {
            val message = value.optString("message")
            if (message.isNotBlank()) return message
            val nested = value.optJSONObject("error")
            if (nested != null) return nested.optString("message").ifBlank { nested.toString() }
            return value.toString()
        }
        return value.toString()
    }

    private fun errorMessage(code: Int, body: String): String {
        val detail = try {
            val json = JSONObject(body)
            json.optString("message").ifBlank {
                json.optJSONObject("error")?.optString("message").orEmpty()
            }.ifBlank { body.take(400) }
        } catch (_: Exception) {
            body.take(400)
        }
        return "HTTP $code: ${detail.ifBlank { "permintaan ditolak" }}"
    }

    private fun request(method: String, path: String, body: String?, readTimeoutMs: Int = 15000): Pair<Int, String> {
        val connection = URL(baseUrl + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 4000
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty(
                "Authorization",
                "Basic " + Base64.encodeToString("opencode:$password".toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
            )
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            connection.disconnect()
        }
    }
}
