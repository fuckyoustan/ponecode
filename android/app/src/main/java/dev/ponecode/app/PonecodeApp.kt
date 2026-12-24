package dev.ponecode.app

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PonecodeApp() {
    val context = LocalContext.current
    val server by ServerController.state.collectAsState()
    val prefs = remember { context.getSharedPreferences("ponecode", Context.MODE_PRIVATE) }
    val initialModel = remember { prefs.getString("model", "").orEmpty() }
    val initialConfigKey = remember {
        runCatching {
            val provider = if (initialModel.isBlank()) {
                null
            } else {
                runCatching { ModelRef.parse(initialModel).providerID }.getOrNull()
            }
            ConfigStore.readProviderKey(context.applicationContext, provider)
        }.getOrNull()
    }
    var modelRef by remember { mutableStateOf(initialModel) }
    var agentId by remember { mutableStateOf(prefs.getString("agent", "").orEmpty()) }
    var apiKey by remember { mutableStateOf(initialConfigKey ?: prefs.getString("api_key", "").orEmpty()) }
    var settingsOpen by remember { mutableStateOf(false) }
    var logOpen by remember { mutableStateOf(false) }
    var messages by remember { mutableStateOf(listOf<OpenCodeClient.ChatMessage>()) }
    var input by remember { mutableStateOf("") }
    var sessionId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var chatError by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf(listOf<OpenCodeClient.ModelOption>()) }
    var agents by remember { mutableStateOf(listOf<OpenCodeClient.AgentOption>()) }
    var optionsLoading by remember { mutableStateOf(false) }
    var optionsError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val canSend = server.phase == ServerController.Phase.RUNNING && !busy && input.isNotBlank()

    fun refreshOptions() {
        if (server.phase != ServerController.Phase.RUNNING) {
            optionsError = "Daftar model dan agen tersedia setelah server siap."
            return
        }
        if (optionsLoading) return
        optionsLoading = true
        optionsError = null
        val client = OpenCodeClient(server.port, ServerController.password(context.applicationContext))
        scope.launch {
            var failure: String? = null
            for (attempt in 0 until 12) {
                var loadedModels = models
                var loadedAgents = agents
                var modelFailure: String? = null
                var agentFailure: String? = null
                try {
                    loadedModels = withContext(Dispatchers.IO) { client.fetchModels() }
                } catch (error: Exception) {
                    modelFailure = "Model gagal dimuat: ${error.message ?: error.javaClass.simpleName}"
                }
                try {
                    loadedAgents = withContext(Dispatchers.IO) { client.fetchAgents() }
                } catch (error: Exception) {
                    agentFailure = "Agen gagal dimuat: ${error.message ?: error.javaClass.simpleName}"
                }
                models = loadedModels
                agents = loadedAgents
                failure = listOfNotNull(modelFailure, agentFailure).joinToString(" ").ifBlank { null }
                if (loadedModels.isNotEmpty() && loadedAgents.isNotEmpty()) break
                if (attempt < 11) delay(500)
            }
            optionsError = failure
            optionsLoading = false
        }
    }

    LaunchedEffect(settingsOpen, server.phase) {
        if (settingsOpen && server.phase == ServerController.Phase.RUNNING) {
            refreshOptions()
        }
    }

    fun sendMessage() {
        val text = input.trim()
        if (text.isEmpty() || busy || server.phase != ServerController.Phase.RUNNING) return
        val modelAtSend = modelRef.trim()
        val agentAtSend = agentId.trim()
        val port = server.port
        input = ""
        chatError = null
        busy = true
        messages = messages + OpenCodeClient.ChatMessage("local-" + System.currentTimeMillis(), "user", text)
        scope.launch {
            try {
                val client = OpenCodeClient(port, ServerController.password(context))
                val targetId: String = sessionId ?: withContext(Dispatchers.IO) {
                    client.createSession(modelAtSend.ifBlank { null }, agentAtSend.ifBlank { null })
                }.also { sessionId = it }
                withContext(Dispatchers.IO) { client.prompt(targetId, text) }
                var completed = false
                var failure: String? = null
                for (attempt in 0 until 240) {
                    val batch = withContext(Dispatchers.IO) { client.fetchMessages(targetId) }
                    if (batch.messages.isNotEmpty()) messages = batch.messages
                    if (batch.done) {
                        completed = true
                        failure = batch.error
                        break
                    }
                    delay(500)
                }
                if (!completed) {
                    chatError = "Balasan belum selesai setelah 2 menit. Server masih memproses giliran ini."
                } else if (failure != null) {
                    chatError = "Model gagal menjawab: $failure"
                }
            } catch (error: Exception) {
                chatError = error.message ?: error.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    fun startNewChat() {
        if (busy) return
        sessionId = null
        messages = emptyList()
        chatError = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PonecodeColors.Paper)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Header(
            canStartNew = !busy && (sessionId != null || messages.isNotEmpty()),
            onNewChat = { startNewChat() },
            onOpenLog = { logOpen = true },
            onOpenSettings = { settingsOpen = true },
        )
        StatusRow(
            server = server,
            restartEnabled = !busy,
            onRestart = { ServerController.restart(context.applicationContext) },
        )
        HorizontalDivider(color = PonecodeColors.Border, thickness = 1.dp)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty()) {
                EmptyState(
                    server = server,
                    modelConfigured = modelRef.isNotBlank(),
                    onRestart = { ServerController.restart(context.applicationContext) },
                )
            } else {
                ChatList(messages = messages, busy = busy)
            }
        }

        HorizontalDivider(color = PonecodeColors.Border, thickness = 1.dp)
        InputDock(
            input = input,
            onInputChange = { input = it },
            enabled = server.phase == ServerController.Phase.RUNNING && !busy,
            canSend = canSend,
            busy = busy,
            chatError = chatError,
            onDismissError = { chatError = null },
            onSend = { sendMessage() },
        )
    }

    if (logOpen) {
        LogDialog(logs = server.logs, onDismiss = { logOpen = false })
    }

    if (settingsOpen) {
        SettingsDialog(
            currentModel = modelRef,
            currentAgent = agentId,
            currentKey = apiKey,
            models = models,
            agents = agents,
            optionsLoading = optionsLoading,
            optionsError = optionsError,
            optionsAvailable = server.phase == ServerController.Phase.RUNNING,
            busy = busy,
            onDismiss = { settingsOpen = false },
            onRefreshOptions = { refreshOptions() },
            onSave = { newModel, newAgent, newKey ->
                prefs.edit()
                    .putString("model", newModel)
                    .putString("agent", newAgent)
                    .putString("api_key", newKey)
                    .apply()
                modelRef = newModel
                agentId = newAgent
                apiKey = newKey
                settingsOpen = false
                sessionId = null
                messages = emptyList()
                chatError = null
                ServerController.restart(context.applicationContext)
            },
            onImported = { imported ->
                val previousProvider = runCatching { ModelRef.parse(modelRef).providerID }.getOrNull()
                val importedModel = imported.model
                val editor = prefs.edit()
                if (importedModel != null) {
                    editor.putString("model", importedModel)
                    modelRef = importedModel
                }
                if (imported.agent != null) {
                    editor.putString("agent", imported.agent)
                    agentId = imported.agent
                }
                if (imported.apiKey != null) {
                    editor.putString("api_key", imported.apiKey)
                    apiKey = imported.apiKey
                } else if (importedModel != null) {
                    val nextProvider = runCatching { ModelRef.parse(importedModel).providerID }.getOrNull()
                    if (nextProvider != previousProvider) {
                        editor.remove("api_key")
                        apiKey = ""
                    }
                }
                editor.apply()
                settingsOpen = false
                sessionId = null
                messages = emptyList()
                chatError = null
                ServerController.restart(context.applicationContext)
            },
        )
    }
}

@Composable
private fun Header(
    canStartNew: Boolean,
    onNewChat: () -> Unit,
    onOpenLog: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Ponecode",
            style = MaterialTheme.typography.titleLarge,
            color = PonecodeColors.Ink,
            modifier = Modifier.weight(1f),
        )
        TopAction(label = "Baru", enabled = canStartNew, onClick = onNewChat)
        TopAction(label = "Log", enabled = true, onClick = onOpenLog)
        TopAction(label = "Atur", enabled = true, onClick = onOpenSettings)
    }
}

@Composable
private fun TopAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun StatusRow(
    server: ServerController.ServerState,
    restartEnabled: Boolean,
    onRestart: () -> Unit,
) {
    val dotColor = when (server.phase) {
        ServerController.Phase.RUNNING -> PonecodeColors.Accent
        ServerController.Phase.STARTING, ServerController.Phase.EXTRACTING -> PonecodeColors.Muted
        ServerController.Phase.FAILED -> PonecodeColors.Error
        ServerController.Phase.STOPPED -> PonecodeColors.Border
    }
    val statusText = when (server.phase) {
        ServerController.Phase.EXTRACTING -> "server lokal: menyiapkan berkas"
        ServerController.Phase.STARTING -> "server lokal: menunggu siap"
        ServerController.Phase.RUNNING -> "server lokal: siap di 127.0.0.1:${server.port}"
        ServerController.Phase.FAILED -> "server lokal: gagal (${server.message})"
        ServerController.Phase.STOPPED -> "server lokal: berhenti"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(8.dp)
                .background(dotColor, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = PonecodeColors.Muted,
            modifier = Modifier.weight(1f),
        )
        if (server.phase == ServerController.Phase.FAILED) {
            TextButton(
                onClick = onRestart,
                enabled = restartEnabled,
                modifier = Modifier.heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(text = "Mulai ulang", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun EmptyState(
    server: ServerController.ServerState,
    modelConfigured: Boolean,
    onRestart: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Text(
            text = "Mau mengerjakan apa?",
            style = MaterialTheme.typography.headlineMedium,
            color = PonecodeColors.Ink,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Ponecode menjalankan server OpenCode di perangkat ini. Tulis perintah di bawah untuk membuka sesi baru.",
            style = MaterialTheme.typography.bodyLarge,
            color = PonecodeColors.Ink,
        )
        Spacer(Modifier.height(24.dp))
        val serverNote = when (server.phase) {
            ServerController.Phase.EXTRACTING -> "Berkas server sedang diekstrak ke penyimpanan aplikasi."
            ServerController.Phase.STARTING -> "Server lokal sedang disiapkan. Pesan bisa dikirim setelah status siap."
            ServerController.Phase.RUNNING -> "Server lokal siap menerima pesan."
            ServerController.Phase.FAILED -> "Server gagal dimulai. Buka Log untuk melihat penyebabnya, lalu mulai ulang."
            ServerController.Phase.STOPPED -> "Server belum berjalan."
        }
        Text(
            text = serverNote,
            style = MaterialTheme.typography.labelMedium,
            color = PonecodeColors.Muted,
        )
        if (!modelConfigured) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Model belum diatur. Buka Atur untuk memilih model dan mengisi API key.",
                style = MaterialTheme.typography.labelMedium,
                color = PonecodeColors.Muted,
            )
        }
        if (server.phase == ServerController.Phase.FAILED) {
            Spacer(Modifier.height(12.dp))
            TextButton(
                onClick = onRestart,
                modifier = Modifier.heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
            ) {
                Text(text = "Mulai ulang server", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ChatList(messages: List<OpenCodeClient.ChatMessage>, busy: Boolean) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length, busy) {
        val count = messages.size + if (busy) 1 else 0
        if (count > 0) {
            listState.scrollToItem(count - 1)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(messages, key = { it.id }) { message ->
            if (message.role == "user") {
                UserBubble(text = message.text)
            } else {
                AssistantMessage(message = message)
            }
        }
        if (busy) {
            item(key = "waiting") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "agen",
                        style = MaterialTheme.typography.labelSmall,
                        color = PonecodeColors.Muted,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "menunggu balasan...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Surface(
            color = PonecodeColors.Ink,
            contentColor = PonecodeColors.Paper,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun AssistantMessage(message: OpenCodeClient.ChatMessage) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "agen",
            style = MaterialTheme.typography.labelSmall,
            color = PonecodeColors.Muted,
        )
        Spacer(Modifier.height(4.dp))
        if (message.text.isNotBlank()) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge,
                color = PonecodeColors.Ink,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (message.error != null) {
            if (message.text.isNotBlank()) Spacer(Modifier.height(6.dp))
            Text(
                text = "gagal: ${message.error}",
                style = MaterialTheme.typography.bodyMedium,
                color = PonecodeColors.Error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (message.text.isBlank() && message.error == null) {
            Text(
                text = "Pesan ini tidak berisi teks.",
                style = MaterialTheme.typography.bodyMedium,
                color = PonecodeColors.Muted,
            )
        }
    }
}

@Composable
private fun InputDock(
    input: String,
    onInputChange: (String) -> Unit,
    enabled: Boolean,
    canSend: Boolean,
    busy: Boolean,
    chatError: String?,
    onDismissError: () -> Unit,
    onSend: () -> Unit,
) {
    Surface(color = PonecodeColors.Surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            if (chatError != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = chatError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onDismissError,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(text = "Tutup", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.weight(1f),
                    enabled = enabled,
                    label = { Text("Pesan") },
                    placeholder = { Text("Tulis pesan") },
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PonecodeColors.Accent,
                        unfocusedBorderColor = PonecodeColors.Border,
                        disabledBorderColor = PonecodeColors.Border,
                        focusedLabelColor = PonecodeColors.Accent,
                        unfocusedLabelColor = PonecodeColors.Muted,
                        disabledLabelColor = PonecodeColors.Muted,
                        cursorColor = PonecodeColors.Accent,
                        focusedContainerColor = PonecodeColors.Paper,
                        unfocusedContainerColor = PonecodeColors.Paper,
                        disabledContainerColor = PonecodeColors.Paper,
                        focusedTextColor = PonecodeColors.Ink,
                        unfocusedTextColor = PonecodeColors.Ink,
                        disabledTextColor = PonecodeColors.Muted,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier.heightIn(min = 56.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PonecodeColors.Accent,
                        contentColor = Color.White,
                        disabledContainerColor = PonecodeColors.Border,
                        disabledContentColor = PonecodeColors.Muted,
                    ),
                ) {
                    Text(text = if (busy) "Tunggu" else "Kirim", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun LogDialog(logs: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PonecodeColors.Surface,
        title = { Text(text = "Log server", style = MaterialTheme.typography.titleLarge) },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(logs.size) { scroll.scrollTo(scroll.maxValue) }
            Box(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(scroll)) {
                Text(
                    text = if (logs.isEmpty()) "Belum ada log." else logs.joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = PonecodeColors.Ink,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Tutup", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun SettingsDialog(
    currentModel: String,
    currentAgent: String,
    currentKey: String,
    models: List<OpenCodeClient.ModelOption>,
    agents: List<OpenCodeClient.AgentOption>,
    optionsLoading: Boolean,
    optionsError: String?,
    optionsAvailable: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRefreshOptions: () -> Unit,
    onSave: (String, String, String) -> Unit,
    onImported: (ImportedConfig) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var modelDraft by remember { mutableStateOf(currentModel) }
    var agentDraft by remember { mutableStateOf(currentAgent) }
    var keyDraft by remember { mutableStateOf(currentKey) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var agentPickerOpen by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val appContext = context.applicationContext
    val locked = busy || importing || saving

    LaunchedEffect(currentModel) {
        val provider = if (currentModel.isBlank()) {
            null
        } else {
            runCatching { ModelRef.parse(currentModel).providerID }.getOrNull()
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching { ConfigStore.readProviderKey(appContext, provider) }.getOrNull()
        }
        if (loaded != null) keyDraft = loaded
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            importError = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val appContext = context.applicationContext
                        val text = ConfigStore.readText(appContext, uri)
                        val imported = ConfigImporter.parse(text)
                        ConfigStore.save(appContext, imported.normalized)
                        imported
                    }
                }
                importing = false
                result.onSuccess { onImported(it) }
                result.onFailure { importError = it.message ?: "File JSON tidak bisa diimpor" }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!importing && !saving) onDismiss() },
        containerColor = PonecodeColors.Surface,
        title = { Text(text = "Pengaturan", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SectionLabel("Model")
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !locked,
                    singleLine = true,
                    label = { Text("Referensi model") },
                    placeholder = { Text("anthropic/claude-sonnet-4-5") },
                    shape = RoundedCornerShape(12.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { modelPickerOpen = true },
                        enabled = !locked && optionsAvailable,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                    ) {
                        Text(text = "Pilih model", style = MaterialTheme.typography.labelLarge)
                    }
                    if (!optionsAvailable) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Tersedia setelah server siap.",
                            style = MaterialTheme.typography.labelSmall,
                            color = PonecodeColors.Muted,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                SectionLabel("Agen")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = agentDraft.ifBlank { "Default server" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = PonecodeColors.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { agentPickerOpen = true },
                        enabled = !locked && optionsAvailable,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(text = "Pilih agen", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (!optionsAvailable) {
                    Text(
                        text = "Daftar model dan agen tersedia setelah server siap.",
                        style = MaterialTheme.typography.labelSmall,
                        color = PonecodeColors.Muted,
                    )
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !locked,
                    singleLine = true,
                    label = { Text("API key") },
                    placeholder = { Text("sk-...") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Kunci dibaca dari dan disimpan ke opencode.json untuk provider model yang dipilih, lalu tetap diteruskan ke server sebagai environment key. Tanpa API key, balasan model akan gagal.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PonecodeColors.Muted,
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = PonecodeColors.Border)
                Spacer(Modifier.height(14.dp))
                SectionLabel("Konfigurasi OpenCode")
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Impor file opencode.json atau .jsonc. Isi file menggantikan konfigurasi global server. Jika ada, model, default_agent, dan API key provider model tersebut dipakai sebagai pilihan awal.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PonecodeColors.Muted,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = !locked,
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                    ) {
                        Text(text = if (importing) "Membaca file..." else "Impor JSON", style = MaterialTheme.typography.labelLarge)
                    }
                    if (importing) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Menyimpan konfigurasi",
                            style = MaterialTheme.typography.labelSmall,
                            color = PonecodeColors.Muted,
                        )
                    }
                }
                if (importError != null) {
                    Text(
                        text = importError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Error,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Menyimpan pengaturan atau mengimpor konfigurasi memulai ulang server dan mengosongkan percakapan di layar.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PonecodeColors.Muted,
                )
                if (saveError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = saveError ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val model = modelDraft.trim()
                    val key = keyDraft.trim()
                    val modelResult = if (model.isEmpty()) {
                        null
                    } else {
                        runCatching { ModelRef.parse(model) }
                    }
                    val refError = modelResult?.exceptionOrNull()?.message
                    if (refError != null) {
                        saveError = refError
                    } else if (key.isNotEmpty() && modelResult == null) {
                        saveError = "Pilih model sebelum menyimpan API key"
                    } else {
                        saveError = null
                        saving = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (modelResult != null) {
                                        ConfigStore.saveProviderKey(appContext, modelResult.getOrThrow().providerID, key)
                                    }
                                }
                            }
                            saving = false
                            result.onSuccess {
                                onSave(model, agentDraft.trim(), key)
                            }.onFailure {
                                saveError = "API key gagal disimpan ke opencode.json: ${it.message ?: it.javaClass.simpleName}"
                            }
                        }
                    }
                },
                enabled = !locked,
            ) {
                Text(text = if (saving) "Menyimpan..." else "Simpan", style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing && !saving) {
                Text(text = "Batal", style = MaterialTheme.typography.labelLarge)
            }
        },
    )

    if (modelPickerOpen) {
        ModelPickerDialog(
            models = models,
            loading = optionsLoading && models.isEmpty(),
            error = if (models.isEmpty()) optionsError else null,
            onRefresh = onRefreshOptions,
            onSelect = { option ->
                modelDraft = option.ref
                modelPickerOpen = false
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        runCatching { ConfigStore.readProviderKey(appContext, option.providerID) }.getOrNull()
                    }
                    keyDraft = loaded.orEmpty()
                }
            },
            onDismiss = { modelPickerOpen = false },
        )
    }
    if (agentPickerOpen) {
        AgentPickerDialog(
            agents = agents,
            selectedId = agentDraft,
            loading = optionsLoading && agents.isEmpty(),
            error = if (agents.isEmpty()) optionsError else null,
            onRefresh = onRefreshOptions,
            onSelect = {
                agentDraft = it
                agentPickerOpen = false
            },
            onDismiss = { agentPickerOpen = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = PonecodeColors.Muted,
    )
}

@Composable
private fun RefreshButton(onRefresh: () -> Unit) {
    TextButton(
        onClick = onRefresh,
        modifier = Modifier.heightIn(min = 44.dp),
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
    ) {
        Text(text = "Muat ulang", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ModelPickerDialog(
    models: List<OpenCodeClient.ModelOption>,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSelect: (OpenCodeClient.ModelOption) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(models, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) {
            models
        } else {
            models.filter {
                it.name.lowercase().contains(needle) ||
                    it.ref.lowercase().contains(needle) ||
                    it.providerID.lowercase().contains(needle)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PonecodeColors.Surface,
        title = { Text(text = "Pilih model", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Cari model") },
                    placeholder = { Text("nama atau provider") },
                    shape = RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.height(8.dp))
                when {
                    loading -> Text(
                        text = "Memuat daftar model...",
                        style = MaterialTheme.typography.labelMedium,
                        color = PonecodeColors.Muted,
                    )
                    error != null -> {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PonecodeColors.Error,
                        )
                        RefreshButton(onRefresh)
                    }
                    models.isEmpty() -> {
                        Text(
                            text = "Server tidak mengembalikan model.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PonecodeColors.Muted,
                        )
                        RefreshButton(onRefresh)
                    }
                    filtered.isEmpty() -> Text(
                        text = "Tidak ada model yang cocok dengan \"$query\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Muted,
                    )
                    else -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(filtered, key = { it.ref }) { option ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(option) }
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(
                                    text = option.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = PonecodeColors.Ink,
                                )
                                Text(
                                    text = option.ref,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PonecodeColors.Muted,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Tutup", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun AgentPickerDialog(
    agents: List<OpenCodeClient.AgentOption>,
    selectedId: String,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PonecodeColors.Surface,
        title = { Text(text = "Pilih agen", style = MaterialTheme.typography.titleLarge) },
        text = {
            when {
                loading -> Text(
                    text = "Memuat daftar agen...",
                    style = MaterialTheme.typography.labelMedium,
                    color = PonecodeColors.Muted,
                )
                error != null -> Column {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = PonecodeColors.Error,
                    )
                    RefreshButton(onRefresh)
                }
                else -> LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    item(key = "default") {
                        AgentRow(
                            name = "Default server",
                            detail = "Ikuti default_agent dari konfigurasi atau bawaan OpenCode",
                            selected = selectedId.isBlank(),
                            onClick = { onSelect("") },
                        )
                    }
                    if (agents.isEmpty()) {
                        item(key = "no-agents") {
                            Text(
                                text = "Server tidak mengembalikan agen utama.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PonecodeColors.Muted,
                            )
                        }
                    }
                    items(agents, key = { it.id }) { agent ->
                        AgentRow(
                            name = agent.name,
                            detail = buildString {
                                append(agent.id)
                                append(" · ")
                                append(if (agent.mode == "primary") "agen utama" else "utama dan subagen")
                                if (agent.description.isNotBlank()) {
                                    append(" · ")
                                    append(agent.description)
                                }
                            },
                            selected = agent.id == selectedId,
                            onClick = { onSelect(agent.id) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Tutup", style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

@Composable
private fun AgentRow(name: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                color = PonecodeColors.Ink,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = PonecodeColors.Muted,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Dipilih",
                style = MaterialTheme.typography.labelSmall,
                color = PonecodeColors.Accent,
            )
        }
    }
}
