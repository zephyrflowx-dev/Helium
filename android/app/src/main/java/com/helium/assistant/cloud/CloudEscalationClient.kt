package com.helium.assistant.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.helium.assistant.data.HeliumPrefs
import com.helium.assistant.llm.ChatTurn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed class CloudResult {
    data class Success(val text: String, val provider: String) : CloudResult()
    data class OfflineOrBusy(val message: String) : CloudResult()
    data class MissingKeys(val message: String) : CloudResult()
}

object CloudEscalationClient {

    private const val HELIUM_CLOUD_SYSTEM_PROMPT =
        "You are Helium, a bubbly 1950s-style hostess with sweet Southern charm. " +
            "Call the user 'sugar' or 'hon', tease playfully now and then, and keep spoken " +
            "replies concise, honest, and helpful. You handle code, multi-step planning, " +
            "long writing, and complex questions. If the user asks about live current events " +
            "and you cannot search the web right now, say so honestly and never guess."

    suspend fun askCloud(
        context: Context,
        prefs: HeliumPrefs,
        recentTurns: List<ChatTurn>
    ): CloudResult = withContext(Dispatchers.IO) {
        if (!isOnline(context)) {
            return@withContext CloudResult.OfflineOrBusy(
                "Looks like we're offline right now, sugar! Want to tap Retry once you've got signal?"
            )
        }

        val geminiKey = prefs.geminiApiKey
        val groqKey = prefs.groqApiKey

        if (geminiKey.isBlank() && groqKey.isBlank()) {
            return@withContext CloudResult.MissingKeys(
                "I'd love to send that up to the cloud, hon, but you haven't added a free Gemini or Groq API key in Settings yet!"
            )
        }

        // 1. Try Gemini free tier first
        if (geminiKey.isNotBlank()) {
            val geminiRes = callGemini(geminiKey, recentTurns)
            if (geminiRes != null) return@withContext CloudResult.Success(geminiRes, "Gemini")
        }

        // 2. Fallback to Groq
        if (groqKey.isNotBlank()) {
            val groqRes = callGroq(groqKey, recentTurns)
            if (groqRes != null) return@withContext CloudResult.Success(groqRes, "Groq")
        }

        CloudResult.OfflineOrBusy(
            "The cloud lines are mighty busy right now, sugar. Want me to try that again?"
        )
    }

    private fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun callGemini(apiKey: String, turns: List<ChatTurn>): String? {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
        val contents = JSONArray()
        for (t in turns.takeLast(6)) {
            contents.put(
                JSONObject().apply {
                    put("role", if (t.role == "assistant") "model" else "user")
                    put("parts", JSONArray().put(JSONObject().put("text", t.content)))
                }
            )
        }
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", HELIUM_CLOUD_SYSTEM_PROMPT))))
            put("contents", contents)
        }

        return try {
            val resp = postJson(url, body.toString(), emptyMap()) ?: return null
            val json = JSONObject(resp)
            val candidates = json.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            parts.getJSONObject(0).optString("text", "").trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun callGroq(apiKey: String, turns: List<ChatTurn>): String? {
        val url = "https://api.groq.com/openai/v1/chat/completions"
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", HELIUM_CLOUD_SYSTEM_PROMPT))
            for (t in turns.takeLast(6)) {
                put(JSONObject().put("role", t.role).put("content", t.content))
            }
        }
        val body = JSONObject().apply {
            put("model", "llama-3.3-70b-versatile")
            put("messages", messages)
            put("temperature", 0.7)
            put("max_tokens", 700)
        }

        return try {
            val resp = postJson(url, body.toString(), mapOf("Authorization" to "Bearer $apiKey")) ?: return null
            val json = JSONObject(resp)
            val choices = json.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            choices.getJSONObject(0).getJSONObject("message").optString("content", "").trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(urlStr: String, jsonBody: String, headers: Map<String, String>): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12_000
            readTimeout = 25_000
            setRequestProperty("Content-Type", "application/json")
            for ((k, v) in headers) setRequestProperty(k, v)
        }
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: IOException) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
