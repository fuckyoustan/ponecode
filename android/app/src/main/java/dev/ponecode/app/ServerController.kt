package dev.ponecode.app

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.ZipInputStream

object ServerController {
    enum class Phase { STOPPED, EXTRACTING, STARTING, RUNNING, FAILED }

    data class ServerState(
        val phase: Phase = Phase.STOPPED,
        val port: Int = 4096,
        val logs: List<String> = emptyList(),
        val message: String = "belum berjalan",
    )

    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state

    private var process: Process? = null

    @Volatile
    private var stopping = false

    fun password(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences("ponecode", Context.MODE_PRIVATE)
        val existing = prefs.getString("server_password", null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val generated = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        prefs.edit().putString("server_password", generated).apply()
        return generated
    }

    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            val current = process
            if (current != null && current.isAlive) return
            stopping = false
        }
        Thread({ runServer(app) }, "ponecode-server").start()
    }

    fun stop() {
        stopping = true
        val current = synchronized(this) { process.also { process = null } }
        current?.destroy()
        _state.update { it.copy(phase = Phase.STOPPED, message = "dihentikan") }
    }

    fun restart(context: Context) {
        val app = context.applicationContext
        Thread({
            val current = synchronized(this) {
                stopping = true
                val old = process
                process = null
                old
            }
            current?.destroy()
            try {
                current?.waitFor()
            } catch (_: InterruptedException) {
            }
            synchronized(this) { stopping = false }
            runServer(app)
        }, "ponecode-restart").start()
    }

    private fun runServer(context: Context) {
        val prefs = context.getSharedPreferences("ponecode", Context.MODE_PRIVATE)
        val prefsKey = prefs.getString("api_key", "")?.trim().orEmpty()
        val model = prefs.getString("model", "")?.trim().orEmpty()
        val configKey = runCatching {
            val provider = if (model.isBlank()) {
                null
            } else {
                runCatching { ModelRef.parse(model).providerID }.getOrNull()
            }
            ConfigStore.readProviderKey(context.applicationContext, provider)
        }.getOrNull()
        val apiKey = configKey ?: prefsKey
        if (configKey != null && configKey != prefsKey) {
            prefs.edit().putString("api_key", configKey).apply()
        }
        val secret = password(context)

        try {
            log("menyiapkan runtime")
            _state.update { it.copy(phase = Phase.EXTRACTING, message = "menyiapkan berkas") }
            val serverDir = File(context.filesDir, "server")
            extractServerIfNeeded(context, serverDir)

            val home = File(context.filesDir, "home")
            val data = File(home, ".local/share")
            val cache = File(home, ".cache")
            val config = File(home, ".config")
            val stateDir = File(home, ".local/state")
            val tmp = File(home, "tmp")
            val workspace = File(home, "workspace")
            listOf(home, data, cache, config, stateDir, tmp, workspace).forEach { it.mkdirs() }

            val node = File(context.applicationInfo.nativeLibraryDir, "libnode.so")
            if (!node.isFile) {
                throw IOException("Runtime Node tidak ditemukan di ${node.absolutePath}")
            }
            if (!node.canExecute()) {
                node.setExecutable(true)
            }
            val entry = File(serverDir, "src/main.mjs")
            if (!entry.isFile) {
                throw IOException("Berkas server tidak ditemukan di ${entry.absolutePath}")
            }

            val port = 4096
            val builder = ProcessBuilder(node.absolutePath, entry.absolutePath)
            builder.directory(workspace)
            builder.redirectErrorStream(true)
            val env = builder.environment()
            env["HOME"] = home.absolutePath
            env["TMPDIR"] = tmp.absolutePath
            env["XDG_DATA_HOME"] = data.absolutePath
            env["XDG_CACHE_HOME"] = cache.absolutePath
            env["XDG_CONFIG_HOME"] = config.absolutePath
            env["XDG_STATE_HOME"] = stateDir.absolutePath
            env["PONECODE_HOST"] = "127.0.0.1"
            env["PONECODE_PORT"] = port.toString()
            env["PONECODE_PASSWORD"] = secret
            env["OPENCODE_DISABLE_FFF"] = "1"
            env["OPENCODE_DISABLE_FILEWATCHER"] = "true"
            env["OPENCODE_DISABLE_CLAUDE_CODE"] = "1"
            val nativeDir = context.applicationInfo.nativeLibraryDir
            val existingLibraryPath = env["LD_LIBRARY_PATH"]
            env["LD_LIBRARY_PATH"] = if (existingLibraryPath.isNullOrBlank()) nativeDir else "$nativeDir:$existingLibraryPath"
            applyProviderKey(env, model, apiKey)

            log("menjalankan server lokal di 127.0.0.1:$port")
            _state.update { it.copy(phase = Phase.STARTING, port = port, message = "menunggu server siap") }
            val proc = builder.start()
            synchronized(this) { process = proc }

            Thread {
                try {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                        lines.forEach { line -> log(line) }
                    }
                } catch (_: IOException) {
                }
            }.start()

            Thread {
                val code = try {
                    proc.waitFor()
                } catch (_: InterruptedException) {
                    -1
                }
                if (!stopping) {
                    log("proses server berhenti dengan kode $code")
                    _state.update { it.copy(phase = Phase.FAILED, message = "server berhenti (kode $code)") }
                }
            }.start()

            val client = OpenCodeClient(port, secret)
            for (attempt in 0 until 120) {
                if (stopping || !proc.isAlive) return
                val ready = try {
                    client.isReady()
                } catch (_: Exception) {
                    false
                }
                if (ready) {
                    log("server siap di http://127.0.0.1:$port")
                    _state.update { it.copy(phase = Phase.RUNNING, message = "siap") }
                    return
                }
                try {
                    Thread.sleep(500)
                } catch (_: InterruptedException) {
                    return
                }
            }
            if (!stopping && proc.isAlive) {
                log("server tidak merespons dalam 60 detik")
                _state.update { it.copy(phase = Phase.FAILED, message = "server tidak merespons") }
            }
        } catch (error: Exception) {
            log("gagal: ${error.message ?: error.javaClass.simpleName}")
            _state.update {
                it.copy(phase = Phase.FAILED, message = error.message ?: "server gagal dimulai")
            }
        }
    }

    private fun applyProviderKey(env: MutableMap<String, String>, model: String, apiKey: String) {
        if (apiKey.isBlank()) return
        val provider = model.substringBefore("/").trim().lowercase()
        when (provider) {
            "anthropic" -> env["ANTHROPIC_API_KEY"] = apiKey
            "openai" -> env["OPENAI_API_KEY"] = apiKey
            "google" -> {
                env["GEMINI_API_KEY"] = apiKey
                env["GOOGLE_GENERATIVE_AI_API_KEY"] = apiKey
            }
            "openrouter" -> env["OPENROUTER_API_KEY"] = apiKey
            "groq" -> env["GROQ_API_KEY"] = apiKey
            "deepseek" -> env["DEEPSEEK_API_KEY"] = apiKey
            "xai" -> env["XAI_API_KEY"] = apiKey
            "mistral" -> env["MISTRAL_API_KEY"] = apiKey
            else -> log("provider '$provider' belum dipetakan ke environment key")
        }
    }

    private fun extractServerIfNeeded(context: Context, serverDir: File) {
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
        } catch (_: Exception) {
            "0"
        }
        val marker = File(context.filesDir, "server-asset-version.txt")
        val markerValue = if (marker.isFile) marker.readText() else ""
        if (serverDir.isDirectory && markerValue == version && File(serverDir, "src/main.mjs").isFile) return

        log("mengekstrak server ke penyimpanan aplikasi")
        if (serverDir.exists()) serverDir.deleteRecursively()
        serverDir.mkdirs()
        val rootPath = serverDir.canonicalPath
        try {
            context.assets.open("server.zip").use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val target = File(serverDir, entry.name)
                        val targetPath = target.canonicalPath
                        if (targetPath != rootPath && !targetPath.startsWith(rootPath + File.separator)) {
                            throw IOException("entri arsip tidak valid: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().buffered().use { out -> zip.copyTo(out) }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            marker.writeText(version)
        } catch (error: Exception) {
            throw IOException("gagal mengekstrak server: ${error.message}", error)
        }
    }

    private fun log(line: String) {
        val trimmed = line.trimEnd()
        if (trimmed.isEmpty()) return
        Log.i("Ponecode", trimmed)
        _state.update { current ->
            val next = (current.logs + trimmed).takeLast(300)
            current.copy(logs = next)
        }
    }
}
