# Helium

A personal on-device voice assistant for Android (Moto G35 5G, 8 GB RAM, Kotlin + Jetpack Compose + `llama.cpp`), with a bubbly 1950s Southern hostess personality.

## Build Order
1. **Model** *(Current Phase)*: Dataset (`dataset/`), Unsloth LoRA fine-tuning of `Qwen3.5-2B` on free Google Colab, GGUF `Q4_K_M` export, and test.
2. **Chat app** (starting with the plain base model).
3. **Voice and character** (`SpeechRecognizer`, `TextToSpeech`, animated 2D character).
4. **Power-button assistant** (Digital Assistant role + ADB backup).
5. **Basic phone actions** (calls, SMS, apps, alarms, timers, reminders, flashlight, volume, brightness, camera, screenshot, system panels, YouTube, Instagram navigation, calculate, notes).
6. **Notifications and accessibility** (including "Allow restricted settings").
7. **Cloud escalation** (Gemini free tier + Groq backup on `[ESCALATE]`).
8. **Extras** (daily briefing with Open-Meteo, low battery & missed call alerts, settings).

---

## Phase 1: Model Fine-Tuning & GGUF Export

### What's included
- `dataset/helium_train.jsonl`: **555** training examples (chat, all 25 JSON actions, `[ESCALATE]`, and multi-turn context — no system prompt).
- `dataset/helium_val.jsonl`: **73** validation examples.
- `scripts/generate_dataset.py`: Deterministic dataset generator (`python3 scripts/generate_dataset.py`).
- `scripts/validate_dataset.py`: Validates JSONL format, allowed actions, `[ESCALATE]`, and persona rules (`python3 scripts/validate_dataset.py`).
- `colab/Helium_Qwen3_5_2B_FineTune.ipynb`: Free Google Colab (T4 GPU) notebook using Unsloth to LoRA fine-tune `unsloth/Qwen3.5-2B` (thinking mode OFF) and export `Q4_K_M` GGUF.

### How to run & test Phase 1
1. Open [Google Colab](https://colab.research.google.com/) and upload `colab/Helium_Qwen3_5_2B_FineTune.ipynb` (or open it directly from GitHub).
2. Set **Runtime -> Change runtime type -> T4 GPU**.
3. Run the cells in order:
   - Installs Unsloth + Transformers v5.
   - Loads `unsloth/Qwen3.5-2B` in 16-bit LoRA (~5 GB VRAM).
   - Downloads `helium_train.jsonl` and `helium_val.jsonl` from this repo.
   - Trains for 3 epochs (~3–5 minutes on T4).
   - Runs test prompts (chat, `call`, `send_sms`, `calculate`, Instagram guardrails, `[ESCALATE]`, multi-turn).
   - Exports the `Q4_K_M` `.gguf` file and optionally copies it to your Google Drive (`MyDrive/Helium`).
4. Check the test outputs in Cell 6 and verify the `.gguf` file is saved. Once you're happy with the results, we'll move on to **Phase 2: Chat app**.
