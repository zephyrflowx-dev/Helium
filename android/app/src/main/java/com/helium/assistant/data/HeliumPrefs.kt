package com.helium.assistant.data

import android.content.Context
import android.content.SharedPreferences

class HeliumPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("helium_prefs", Context.MODE_PRIVATE)

    var modelPath: String
        get() = prefs.getString("model_path", "") ?: ""
        set(v) = prefs.edit().putString("model_path", v).apply()

    var useBaseModelPrompt: Boolean
        get() = prefs.getBoolean("use_base_model_prompt", false)
        set(v) = prefs.edit().putBoolean("use_base_model_prompt", v).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(v) = prefs.edit().putString("gemini_api_key", v.trim()).apply()

    var groqApiKey: String
        get() = prefs.getString("groq_api_key", "") ?: ""
        set(v) = prefs.edit().putString("groq_api_key", v.trim()).apply()

    var voicePitch: Float
        get() = prefs.getFloat("voice_pitch", 1.22f)
        set(v) = prefs.edit().putFloat("voice_pitch", v.coerceIn(0.7f, 1.8f)).apply()

    var voiceRate: Float
        get() = prefs.getFloat("voice_rate", 1.05f)
        set(v) = prefs.edit().putFloat("voice_rate", v.coerceIn(0.6f, 1.6f)).apply()

    var ttsEnabled: Boolean
        get() = prefs.getBoolean("tts_enabled", true)
        set(v) = prefs.edit().putBoolean("tts_enabled", v).apply()

    var confirmSensitiveActions: Boolean
        get() = prefs.getBoolean("confirm_sensitive_actions", true)
        set(v) = prefs.edit().putBoolean("confirm_sensitive_actions", v).apply()

    var lowBatteryAlertEnabled: Boolean
        get() = prefs.getBoolean("low_battery_alert", true)
        set(v) = prefs.edit().putBoolean("low_battery_alert", v).apply()

    var missedCallAlertEnabled: Boolean
        get() = prefs.getBoolean("missed_call_alert", true)
        set(v) = prefs.edit().putBoolean("missed_call_alert", v).apply()

    var threads: Int
        get() = prefs.getInt("llama_threads", 4)
        set(v) = prefs.edit().putInt("llama_threads", v.coerceIn(2, 8)).apply()
}
