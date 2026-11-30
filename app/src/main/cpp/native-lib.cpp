#include <jni.h>
#include <llama.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>
#include <cstdio>
#include <cstring>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "HexagonLLM", __VA_ARGS__)

struct Engine {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    int fd = -1;
};

static std::once_flag backend_once;

extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeEngineStatus(JNIEnv * env, jobject) {
    return env->NewStringUTF("llama.cpp linked · CPU backend");
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeLoadModel(JNIEnv * env, jobject, jint fd, jint nCtx, jint nThreads) {
    std::call_once(backend_once, [] { llama_backend_init(); });
    auto * engine = new Engine();
    engine->fd = fd;
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);

    llama_model_params mp = llama_model_default_params();
    mp.use_mmap = true;
    engine->model = llama_model_load_from_file(path, mp);
    if (!engine->model) {
        LOGE("Failed to load model from %s", path);
        delete engine;
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t)nCtx;
    cp.n_batch = 128;
    cp.n_ubatch = 128;
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    engine->ctx = llama_init_from_model(engine->model, cp);
    if (!engine->ctx) {
        llama_model_free(engine->model);
        delete engine;
        return 0;
    }
    return reinterpret_cast<jlong>(engine);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeGenerate(JNIEnv * env, jobject, jlong handle, jstring prompt, jint maxTokens) {
    auto * engine = reinterpret_cast<Engine *>(handle);
    if (!engine || !engine->ctx || !engine->model) return env->NewStringUTF("No model is loaded.");
    const char * input = env->GetStringUTFChars(prompt, nullptr);
    const llama_vocab * vocab = llama_model_get_vocab(engine->model);
    std::vector<llama_token> tokens(input ? std::strlen(input) + 32 : 64);
    int32_t count = llama_tokenize(vocab, input, (int32_t)std::strlen(input), tokens.data(), (int32_t)tokens.size(), true, true);
    if (count < 0) {
        tokens.resize((size_t)-count);
        count = llama_tokenize(vocab, input, (int32_t)std::strlen(input), tokens.data(), (int32_t)tokens.size(), true, true);
    }
    env->ReleaseStringUTFChars(prompt, input);
    if (count <= 0) return env->NewStringUTF("Could not tokenize prompt.");
    tokens.resize((size_t)count);
    llama_memory_clear(llama_get_memory(engine->ctx), true);
    llama_batch batch = llama_batch_get_one(tokens.data(), (int32_t)tokens.size());
    if (llama_decode(engine->ctx, batch) != 0) return env->NewStringUTF("Prompt evaluation failed.");

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    std::string output;
    std::vector<char> piece(512);
    for (int i = 0; i < maxTokens; ++i) {
        llama_token token = llama_sampler_sample(sampler, engine->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        int n = llama_token_to_piece(vocab, token, piece.data(), (int)piece.size(), 0, true);
        if (n > 0) output.append(piece.data(), (size_t)n);
        llama_token next = token;
        llama_batch nextBatch = llama_batch_get_one(&next, 1);
        if (llama_decode(engine->ctx, nextBatch) != 0) break;
    }
    llama_sampler_free(sampler);
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeFreeModel(JNIEnv *, jobject, jlong handle) {
    auto * engine = reinterpret_cast<Engine *>(handle);
    if (!engine) return;
    if (engine->ctx) llama_free(engine->ctx);
    if (engine->model) llama_model_free(engine->model);
    delete engine;
}
