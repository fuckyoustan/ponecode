package dev.ponecode.app

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

object ConfigStore {
    const val MAX_BYTES = 1_000_000

    fun globalConfigFile(context: Context): File =
        File(File(context.filesDir, "home/.config/opencode"), "opencode.json")

    fun readText(context: Context, uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("File tidak bisa dibaca")
        val bytes = stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_BYTES) throw IllegalArgumentException("File JSON terlalu besar (maksimal 1 MB)")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }

    fun readProviderKey(context: Context, providerID: String?): String? {
        val info = readConfigObject(context) ?: return null
        if (!providerID.isNullOrBlank()) return ConfigImporter.extractProviderKey(info, providerID)
        return ConfigImporter.extractSingleProviderKey(info)?.apiKey
    }

    fun saveProviderKey(context: Context, providerID: String, apiKey: String) {
        val target = globalConfigFile(context)
        val info = if (target.isFile) {
            val text = target.readText(Charsets.UTF_8)
            if (text.isBlank()) JSONObject() else ConfigImporter.parseObject(text)
        } else {
            JSONObject()
        }
        val updated = ConfigImporter.withProviderKey(info, providerID, apiKey)
        save(context, updated.toString(2))
    }

    fun save(context: Context, normalized: String) {
        val target = globalConfigFile(context)
        val dir = target.parentFile ?: throw IOException("Folder konfigurasi tidak ditemukan")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Folder konfigurasi tidak bisa dibuat")
        val temp = File(dir, "opencode.json.tmp")
        try {
            temp.writeText(normalized, Charsets.UTF_8)
            if (!temp.renameTo(target)) throw IOException("Konfigurasi tidak bisa disimpan")
        } finally {
            if (temp.exists()) temp.delete()
        }
        File(dir, "opencode.jsonc").delete()
    }

    private fun readConfigObject(context: Context): JSONObject? {
        val file = globalConfigFile(context)
        if (!file.isFile) return null
        val text = file.readText(Charsets.UTF_8)
        if (text.isBlank()) return null
        return ConfigImporter.parseObject(text)
    }
}
