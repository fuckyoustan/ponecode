package dev.ponecode.app

import android.content.Context
import android.net.Uri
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
}
