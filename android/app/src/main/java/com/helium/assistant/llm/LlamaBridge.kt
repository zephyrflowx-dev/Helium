package com.helium.assistant.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ChatTurn(
    val role: String, // "user" or "assistant"
    val content: String
)

object LlamaBridge {
    private val mutex = Mutex()
    private var modelHandle: Long = 0L
    private var loadedPath: String? = null
    private var libraryLoaded = false

    init {
        try {
            System.loadLibrary("helium_jni")
            nativeInitBackend()
            libraryLoaded = true
        } catch (t: UnsatisfiedLinkError) {
            libraryLoaded = false
        }
    }

    fun isNativeReady(): Boolean = libraryLoaded
    fun isModelLoaded(): Boolean = modelHandle != 0L
    fun currentModelPath(): String? = loadedPath

    suspend fun loadModel(path: String, threads: Int = 4, contextSize: Int = 2048): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!libraryLoaded) {
                    return@withLock Result.failure(IllegalStateException("Native llama.cpp library not loaded"))
                }
                val file = File(path)
                if (!file.exists() || !file.canRead()) {
                    return@withLock Result.failure(IllegalArgumentException("Model file not found: $path"))
                }
                if (modelHandle != 0L) {
                    nativeUnloadModel(modelHandle)
                    modelHandle = 0L
                    loadedPath = null
                }
                val handle = nativeLoadModel(path, threads, contextSize)
                if (handle == 0L) {
                    Result.failure(RuntimeException("llama.cpp failed to load $path"))
                } else {
                    modelHandle = handle
                    loadedPath = path
                    Result.success(Unit)
                }
            }
        }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (modelHandle != 0L) {
                nativeUnloadModel(modelHandle)
                modelHandle = 0L
                loadedPath = null
            }
        }
    }

    suspend fun generateReply(
        recentTurns: List<ChatTurn>,
        useBaseModelSystemPrompt: Boolean = false,
        maxTokens: Int = 180,
        temperature: Float = 0.6f,
        topP: Float = 0.9f
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (modelHandle == 0L) {
                return@withLock Result.failure(IllegalStateException("No GGUF model loaded"))
            }
            val prompt = buildQwen35Prompt(recentTurns, useBaseModelSystemPrompt)
            val raw = nativeGenerate(modelHandle, prompt, maxTokens, temperature, topP)
            val cleaned = cleanResponse(raw)
            Result.success(cleaned)
        }
    }

    /**
     * Formats the last few turns using Qwen3.5 ChatML with thinking mode OFF.
     * No system prompt is used for the fine-tuned Helium model.
     */
    internal fun buildQwen35Prompt(
        recentTurns: List<ChatTurn>,
        useBaseModelSystemPrompt: Boolean
    ): String {
        val sb = StringBuilder()
        if (useBaseModelSystemPrompt) {
            sb.append("<|im_start|>system\n")
            sb.append(
                "You are Helium, a bubbly 1950s Southern hostess. Call the user sugar or hon, " +
                    "keep replies short, honest, and playful. For phone commands, reply ONLY with " +
                    "single-line JSON {\"action\":\"...\",\"say\":\"...\"}. For coding, planning, " +
                    "long writing, or current events, reply ONLY with [ESCALATE]."
            )
            sb.append("\n<|im_end|>\n")
        }

        val window = recentTurns.takeLast(6)
        for (turn in window) {
            sb.append("<|im_start|>").append(turn.role).append("\n")
            sb.append(turn.content.trim())
            sb.append("<|im_end|>\n")
        }
        // Seed empty <think> block so Qwen3.5 stays in fast non-thinking mode
        sb.append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
        return sb.toString()
    }

    internal fun cleanResponse(raw: String): String {
        var text = raw.trim()
        // Strip any stray <think>...</think> block if emitted
        val thinkEnd = text.indexOf("</think>")
        if (thinkEnd >= 0) {
            text = text.substring(thinkEnd + "</think>".length).trim()
        }
        return text
            .removePrefix("<think>")
            .replace("<|im_end|>", "")
            .trim()
    }

    private external fun nativeInitBackend()
    private external fun nativeFreeBackend()
    private external fun nativeLoadModel(path: String, nThreads: Int, nCtx: Int): Long
    private external fun nativeUnloadModel(handle: Long)
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temp: Float,
        topP: Float
    ): String
}
