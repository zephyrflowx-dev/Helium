# Helium

A personal on-device voice assistant for Android (Moto G35 5G, 8 GB RAM, Kotlin + Jetpack Compose + `llama.cpp`), with a bubbly 1950s Southern hostess personality.

## All 8 Phases Implemented

1. **Model**: `dataset/helium_train.jsonl` (555 examples), `dataset/helium_val.jsonl` (73 examples), `scripts/generate_dataset.py`, `scripts/validate_dataset.py`, and `colab/Helium_Qwen3_5_2B_FineTune.ipynb` (Unsloth LoRA + `Q4_K_M` GGUF export, thinking mode OFF).
2. **Chat App + On-Device `llama.cpp` JNI**: `android/app/src/main/cpp/helium_jni.cpp`, `LlamaBridge.kt`, `ModelManager.kt` (supports picking your fine-tuned `.gguf` or one-tap downloading the base `Qwen3.5-2B-Q4_K_M.gguf` for testing), persistent SQLite chat history (`HeliumDb.kt`).
3. **Voice & Animated 2D Character**: `VoiceManager.kt` (`SpeechRecognizer` + pitched `TextToSpeech`), `HeliumAvatar.kt` (idle, listening, thinking, talking).
4. **Power-Button Digital Assistant**: `HeliumVoiceInteractionService`, `HeliumVoiceInteractionSessionService`, `HeliumRecognitionService`, and `ASSIST` intent handling so power-button long press opens Helium listening.
5. **All 25 Phone Actions**: `ActionExecutor.kt`, `MathConverter.kt` (math + unit conversions), `WeatherService.kt` (Open-Meteo), strict allowlist (`call`, `send_sms`, `open_app`, `set_alarm`, `set_timer`, `set_reminder`, `flashlight`, `volume`, `brightness`, `open_settings`, `camera`, `screenshot`, `go_back`, `go_home`, `scroll`, `tap_text`, `youtube_search`, `open_instagram`, `read_notifications`, `reply_notification`, `weather`, `briefing`, `calculate`, `save_note`, `recall_notes`), plus Share Draft button for captions/titles.
6. **Notifications & Accessibility**: `HeliumNotificationListenerService` (read + inline `RemoteInput` reply), `HeliumAccessibilityService` (only when asked), and in-app "Allow restricted settings" guide for sideloaded APKs on Android 14+.
7. **Cloud Escalation**: `CloudEscalationClient.kt` (only on `[ESCALATE]`, Gemini free tier first, Groq backup, honest about current events, Retry button when offline/busy).
8. **Extras & Settings**: Daily briefing (time, battery, calendar, Open-Meteo), local "remember this" notes, low battery & missed call alerts, and `SettingsScreen.kt`.

---

## Building & Installing the APK
- Every push to `main` runs `.github/workflows/build-apk.yml` on GitHub Actions, runs unit tests, and uploads `helium-debug-apk` (`app-debug.apk`).
- Download `app-debug.apk` from the **Actions** tab on GitHub and install it on your Moto G35 5G.
- **Sideloaded Permissions (Android 14+)**: Go to *Settings → Apps → Helium → ⋮ (top right) → Allow restricted settings* before enabling Accessibility or Notification Listener.
- **Power-Button Assistant**: *Settings → Apps → Default apps → Digital assistant app → Helium* (or use the ADB commands in Helium's Settings screen).
