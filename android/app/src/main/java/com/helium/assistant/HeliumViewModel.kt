package com.helium.assistant

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.helium.assistant.actions.ActionExecutor
import com.helium.assistant.actions.ActionOutcome
import com.helium.assistant.actions.PendingConfirmation
import com.helium.assistant.cloud.CloudEscalationClient
import com.helium.assistant.cloud.CloudResult
import com.helium.assistant.data.ChatMessageEntity
import com.helium.assistant.data.HeliumDb
import com.helium.assistant.data.HeliumPrefs
import com.helium.assistant.data.NoteEntity
import com.helium.assistant.llm.ChatTurn
import com.helium.assistant.llm.LlamaBridge
import com.helium.assistant.llm.ModelManager
import com.helium.assistant.ui.AvatarState
import com.helium.assistant.voice.VoiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import java.io.File

class HeliumViewModel(app: Application) : AndroidViewModel(app) {

    val prefs = HeliumPrefs(app)
    val db = HeliumDb(app)
    val voice = VoiceManager(app, prefs)

    private val _messages = MutableStateFlow<List<ChatMessageEntity>>(emptyList())
    val messages: StateFlow<List<ChatMessageEntity>> = _messages.asStateFlow()

    private val _notes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val notes: StateFlow<List<NoteEntity>> = _notes.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _modelStatus = MutableStateFlow("No model loaded")
    val modelStatus: StateFlow<String> = _modelStatus.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    private val _downloadLabel = MutableStateFlow("")
    val downloadLabel: StateFlow<String> = _downloadLabel.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    val avatarState: StateFlow<AvatarState> = combine(
        voice.isListening,
        _isThinking,
        voice.isSpeaking
    ) { listening, thinking, speaking ->
        when {
            listening -> AvatarState.LISTENING
            thinking -> AvatarState.THINKING
            speaking -> AvatarState.TALKING
            else -> AvatarState.IDLE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AvatarState.IDLE)

    init {
        refreshHistory()
        refreshNotes()
        autoLoadSavedModel()
    }

    fun refreshHistory() {
        _messages.value = db.getMessages()
    }

    fun refreshNotes() {
        _notes.value = db.searchNotes("")
    }

    fun deleteNote(id: Long) {
        db.deleteNote(id)
        refreshNotes()
    }

    fun clearChat() {
        db.clearMessages()
        refreshHistory()
    }

    private fun autoLoadSavedModel() {
        val saved = prefs.modelPath
        if (saved.isNotBlank() && File(saved).exists()) {
            loadModel(saved)
        } else {
            val first = ModelManager.listModels(getApplication()).firstOrNull()
            if (first != null) {
                loadModel(first.absolutePath)
            }
        }
    }

    fun loadModel(path: String) {
        viewModelScope.launch {
            _modelStatus.value = "Loading ${File(path).name}..."
            val res = LlamaBridge.loadModel(path, threads = prefs.threads)
            res.fold(
                onSuccess = {
                    prefs.modelPath = path
                    _modelStatus.value = "Ready: ${File(path).name}"
                },
                onFailure = { e ->
                    _modelStatus.value = "Load failed: ${e.message}"
                }
            )
        }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            _downloadProgress.value = 0f
            _downloadLabel.value = "Copying GGUF..."
            val res = ModelManager.importModelFromUri(getApplication(), uri) { p ->
                _downloadProgress.value = p
                _downloadLabel.value = "Copying ${(p * 100).toInt()}%"
            }
            _downloadProgress.value = null
            _downloadLabel.value = ""
            res.fold(
                onSuccess = { file -> loadModel(file.absolutePath) },
                onFailure = { e -> _modelStatus.value = "Import failed: ${e.message}" }
            )
        }
    }

    fun downloadBaseModel() {
        if (_downloadProgress.value != null) return
        viewModelScope.launch {
            _downloadProgress.value = 0f
            _downloadLabel.value = "Starting download..."
            val res = ModelManager.downloadBaseModel(getApplication()) { p, mb ->
                _downloadProgress.value = p
                _downloadLabel.value = "Downloading base model ($mb)"
            }
            _downloadProgress.value = null
            _downloadLabel.value = ""
            res.fold(
                onSuccess = { file -> loadModel(file.absolutePath) },
                onFailure = { e -> _modelStatus.value = "Download failed: ${e.message}" }
            )
        }
    }

    fun startListening() {
        voice.startListening(
            onResult = { spoken -> sendUserMessage(spoken) },
            onError = { err ->
                // Only show if not a silent timeout
                appendAssistantMessage(err)
            }
        )
    }

    fun sendUserMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return

        val userMsg = ChatMessageEntity(role = "user", text = text)
        db.insertMessage(userMsg)
        refreshHistory()

        viewModelScope.launch {
            _isThinking.value = true
            try {
                if (!LlamaBridge.isModelLoaded()) {
                    val reply = "I don't have a model loaded yet, sugar! Open Settings (top right) to pick or download a GGUF model."
                    appendAssistantMessage(reply, speak = true)
                    return@launch
                }

                val recentTurns = _messages.value.takeLast(6).map {
                    ChatTurn(role = it.role, content = it.text)
                }

                val gen = LlamaBridge.generateReply(
                    recentTurns = recentTurns,
                    useBaseModelSystemPrompt = prefs.useBaseModelPrompt
                )

                val output = gen.getOrElse { e ->
                    appendAssistantMessage("Oops, my brain had a hiccup: ${e.message}", speak = true)
                    return@launch
                }

                when {
                    output == "[ESCALATE]" || output.startsWith("[ESCALATE]") -> {
                        handleCloudEscalation(recentTurns, text)
                    }
                    output.trimStart().startsWith("{") -> {
                        val json = ActionExecutor.parseActionJson(output)
                        if (json == null) {
                            appendAssistantMessage(
                                "Whoops, I got a little tongue-tied there, sugar—could you say that again?",
                                speak = true
                            )
                        } else {
                            runActionJson(json, confirmed = false)
                        }
                    }
                    else -> {
                        val clean = output.ifBlank { "I'm right here, sugar! Say that one more time?" }
                        appendAssistantMessage(clean, speak = true)
                    }
                }
            } finally {
                _isThinking.value = false
            }
        }
    }

    private suspend fun runActionJson(json: org.json.JSONObject, confirmed: Boolean) {
        when (val outcome = ActionExecutor.execute(getApplication(), db, prefs, json, confirmed)) {
            is ActionOutcome.Executed -> {
                refreshNotes()
                appendAssistantMessage(
                    text = outcome.spokenText,
                    actionLabel = outcome.actionLabel,
                    speak = true
                )
            }
            is ActionOutcome.NeedsConfirmation -> {
                _pendingConfirmation.value = outcome.pending
                voice.speak("Just checking, sugar: ${outcome.pending.summary}")
            }
            is ActionOutcome.InvalidJson -> {
                appendAssistantMessage(outcome.message, speak = true)
            }
        }
    }

    fun confirmPendingAction() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        viewModelScope.launch {
            _isThinking.value = true
            try {
                runActionJson(pending.rawJson, confirmed = true)
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun cancelPendingAction() {
        _pendingConfirmation.value = null
        appendAssistantMessage("Cancelled that for you, sugar!", speak = true)
    }

    fun retryCloud(originalQuery: String) {
        viewModelScope.launch {
            _isThinking.value = true
            try {
                val turns = _messages.value.takeLast(6).map { ChatTurn(it.role, it.text) }
                handleCloudEscalation(turns, originalQuery)
            } finally {
                _isThinking.value = false
            }
        }
    }

    private suspend fun handleCloudEscalation(recentTurns: List<ChatTurn>, originalQuery: String) {
        when (val res = CloudEscalationClient.askCloud(getApplication(), prefs, recentTurns)) {
            is CloudResult.Success -> {
                appendAssistantMessage(
                    text = res.text,
                    actionLabel = "Cloud (${res.provider})",
                    isCloud = true,
                    speak = true
                )
            }
            is CloudResult.OfflineOrBusy -> {
                appendAssistantMessage(
                    text = res.message,
                    isCloud = true,
                    canRetryCloud = true,
                    originalUserQuery = originalQuery,
                    speak = true
                )
            }
            is CloudResult.MissingKeys -> {
                appendAssistantMessage(res.message, isCloud = true, speak = true)
            }
        }
    }

    private fun appendAssistantMessage(
        text: String,
        actionLabel: String? = null,
        isCloud: Boolean = false,
        canRetryCloud: Boolean = false,
        originalUserQuery: String? = null,
        speak: Boolean = false
    ) {
        db.insertMessage(
            ChatMessageEntity(
                role = "assistant",
                text = text,
                actionLabel = actionLabel,
                isCloud = isCloud,
                canRetryCloud = canRetryCloud,
                originalUserQuery = originalUserQuery
            )
        )
        refreshHistory()
        if (speak) {
            voice.speak(text)
        }
    }

    override fun onCleared() {
        super.onCleared()
        voice.release()
    }
}
