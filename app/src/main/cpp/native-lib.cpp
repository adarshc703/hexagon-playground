#include <jni.h>
#include <llama.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>
#include <cstring>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "HexagonLLM", __VA_ARGS__)

struct Engine {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
};

static std::once_flag backend_once;
static std::mutex error_mutex;
static std::string last_error = "No load attempt yet.";

static void set_error(const std::string & message) {
    std::lock_guard<std::mutex> lock(error_mutex);
    last_error = message;
    LOGE("%s", message.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeEngineStatus(JNIEnv * env, jobject) {
    return env->NewStringUTF("llama.cpp linked · CPU backend");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeLastError(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(error_mutex);
    return env->NewStringUTF(last_error.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeLoadModel(JNIEnv * env, jobject, jstring modelPath, jint nCtx, jint nThreads) {
    std::call_once(backend_once, [] { llama_backend_init(); });
    if (modelPath == nullptr) {
        set_error("Model path is empty.");
        return 0;
    }
    const char * path = env->GetStringUTFChars(modelPath, nullptr);
    if (path == nullptr) {
        set_error("Could not read model path from Android.");
        return 0;
    }

    auto * engine = new Engine();
    llama_model_params mp = llama_model_default_params();
    engine->model = llama_model_load_from_file(path, mp);
    if (!engine->model) {
        set_error(std::string("llama.cpp could not open or parse the GGUF file: ") + path +
                  ". Check that it is a valid, supported GGUF and that enough memory is available.");
        env->ReleaseStringUTFChars(modelPath, path);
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
    env->ReleaseStringUTFChars(modelPath, path);
    if (!engine->ctx) {
        set_error("The GGUF model opened, but context creation failed. This usually means insufficient RAM; try closing other apps or using a smaller context.");
        llama_model_free(engine->model);
        delete engine;
        return 0;
    }
    set_error("Model loaded successfully.");
    return reinterpret_cast<jlong>(engine);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_adarsh_hexagonplayground_MainActivity_nativeGenerate(JNIEnv * env, jobject, jlong handle, jstring prompt, jint maxTokens, jobject callback) {
    auto * engine = reinterpret_cast<Engine *>(handle);
    if (!engine || !engine->ctx || !engine->model) return env->NewStringUTF("No model is loaded.");
    if (prompt == nullptr) return env->NewStringUTF("Prompt is empty.");
    const char * input = env->GetStringUTFChars(prompt, nullptr);
    if (!input) return env->NewStringUTF("Could not read prompt.");
    const llama_vocab * vocab = llama_model_get_vocab(engine->model);
    std::vector<llama_token> tokens(std::strlen(input) + 32);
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
    if (llama_decode(engine->ctx, batch) != 0) return env->NewStringUTF("Prompt evaluation failed. The prompt may exceed the model context or available memory.");

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    std::string output;
    std::string pending;
    jclass callbackClass = callback ? env->GetObjectClass(callback) : nullptr;
    jmethodID onToken = callbackClass ? env->GetMethodID(callbackClass, "onNativeToken", "(Ljava/lang/String;)V") : nullptr;
    std::vector<char> piece(512);
    for (int i = 0; i < maxTokens; ++i) {
        llama_token token = llama_sampler_sample(sampler, engine->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        int n = llama_token_to_piece(vocab, token, piece.data(), (int)piece.size(), 0, true);
        if (n > 0) { output.append(piece.data(), (size_t)n); pending.append(piece.data(), (size_t)n); }
        if (onToken && (i % 4 == 3 || llama_vocab_is_eog(vocab, token))) {
            jstring chunk = env->NewStringUTF(pending.c_str());
            if (chunk) { env->CallVoidMethod(callback, onToken, chunk); env->DeleteLocalRef(chunk); }
            pending.clear();
            if (env->ExceptionCheck()) env->ExceptionClear();
        }
        llama_batch nextBatch = llama_batch_get_one(&token, 1);
        if (llama_decode(engine->ctx, nextBatch) != 0) { set_error("Generation stopped because llama.cpp could not evaluate the next token. Context or memory may be exhausted."); break; }
    }
    if (onToken && !pending.empty()) {
        jstring chunk = env->NewStringUTF(pending.c_str());
        if (chunk) { env->CallVoidMethod(callback, onToken, chunk); env->DeleteLocalRef(chunk); }
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
    if (callbackClass) env->DeleteLocalRef(callbackClass);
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
