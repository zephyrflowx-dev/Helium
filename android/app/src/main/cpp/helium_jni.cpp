#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <cstring>

#include "llama.h"

#define TAG "HeliumJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

struct HeliumContext {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
};

extern "C" {

JNIEXPORT void JNICALL
Java_com_helium_assistant_llm_LlamaBridge_nativeInitBackend(JNIEnv * env, jobject /*thiz*/) {
    llama_backend_init();
    LOGI("llama_backend_init complete");
}

JNIEXPORT void JNICALL
Java_com_helium_assistant_llm_LlamaBridge_nativeFreeBackend(JNIEnv * env, jobject /*thiz*/) {
    llama_backend_free();
    LOGI("llama_backend_free complete");
}

JNIEXPORT jlong JNICALL
Java_com_helium_assistant_llm_LlamaBridge_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring model_path,
        jint n_threads,
        jint n_ctx) {
    const char * path = env->GetStringUTFChars(model_path, nullptr);
    if (!path) return 0;

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = true;
    mparams.n_gpu_layers = 0; // CPU only on Moto G35 5G (8 GB RAM)

    llama_model * model = llama_model_load_from_file(path, mparams);
    env->ReleaseStringUTFChars(model_path, path);

    if (!model) {
        LOGE("Failed to load GGUF model");
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(n_ctx > 0 ? n_ctx : 2048);
    cparams.n_batch = 512;
    cparams.n_threads = n_threads > 0 ? n_threads : 4;
    cparams.n_threads_batch = cparams.n_threads;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Failed to create llama_context");
        llama_model_free(model);
        return 0;
    }

    auto * hctx = new HeliumContext();
    hctx->model = model;
    hctx->ctx = ctx;
    LOGI("Model loaded successfully (n_ctx=%u, threads=%d)", cparams.n_ctx, cparams.n_threads);
    return reinterpret_cast<jlong>(hctx);
}

JNIEXPORT void JNICALL
Java_com_helium_assistant_llm_LlamaBridge_nativeUnloadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle) {
    if (handle == 0) return;
    auto * hctx = reinterpret_cast<HeliumContext *>(handle);
    if (hctx->ctx) llama_free(hctx->ctx);
    if (hctx->model) llama_model_free(hctx->model);
    delete hctx;
    LOGI("Model unloaded");
}

JNIEXPORT jstring JNICALL
Java_com_helium_assistant_llm_LlamaBridge_nativeGenerate(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong handle,
        jstring jprompt,
        jint max_tokens,
        jfloat temp,
        jfloat top_p) {
    if (handle == 0) {
        return env->NewStringUTF("");
    }
    auto * hctx = reinterpret_cast<HeliumContext *>(handle);
    const char * prompt_c = env->GetStringUTFChars(jprompt, nullptr);
    if (!prompt_c) return env->NewStringUTF("");
    std::string prompt(prompt_c);
    env->ReleaseStringUTFChars(jprompt, prompt_c);

    const llama_vocab * vocab = llama_model_get_vocab(hctx->model);

    // Clear KV memory so each prompt with recent turns evaluates cleanly
    llama_memory_clear(llama_get_memory(hctx->ctx), true);

    // Tokenize prompt
    int n_prompt = -llama_tokenize(vocab, prompt.c_str(), static_cast<int>(prompt.size()), nullptr, 0, true, true);
    if (n_prompt <= 0) {
        LOGE("Tokenization failed");
        return env->NewStringUTF("");
    }

    std::vector<llama_token> tokens(n_prompt);
    if (llama_tokenize(vocab, prompt.c_str(), static_cast<int>(prompt.size()), tokens.data(), tokens.size(), true, true) < 0) {
        LOGE("Tokenization failed on second pass");
        return env->NewStringUTF("");
    }

    // Evaluate prompt in batches
    llama_batch batch = llama_batch_get_one(tokens.data(), static_cast<int>(tokens.size()));
    if (llama_decode(hctx->ctx, batch) != 0) {
        LOGE("llama_decode failed on prompt");
        return env->NewStringUTF("");
    }

    // Sampler chain
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string result;
    const int limit = max_tokens > 0 ? max_tokens : 160;

    for (int i = 0; i < limit; ++i) {
        llama_token new_token = llama_sampler_sample(smpl, hctx->ctx, -1);
        if (llama_vocab_is_eog(vocab, new_token)) {
            break;
        }

        char buf[256];
        int n = llama_token_to_piece(vocab, new_token, buf, sizeof(buf), 0, true);
        if (n > 0) {
            result.append(buf, n);
        }

        // Stop if <|im_end|> leaked into text
        if (result.find("<|im_end|>") != std::string::npos) {
            size_t pos = result.find("<|im_end|>");
            result.erase(pos);
            break;
        }

        llama_batch next_batch = llama_batch_get_one(&new_token, 1);
        if (llama_decode(hctx->ctx, next_batch) != 0) {
            LOGE("llama_decode failed during generation");
            break;
        }
    }

    llama_sampler_free(smpl);
    return env->NewStringUTF(result.c_str());
}

} // extern "C"
