// The JNI bridge between MedBack's LocalBackend and llama.cpp.
//
// Deliberately thin: load a model, generate tokens, free it. No tools, no templates, no cleverness
// on this side - the loop and the protocol live in Kotlin where they can be tested.
#include <jni.h>
#include <android/log.h>

#include <string>
#include <vector>

#include "llama.h"

namespace {

constexpr const char *TAG = "MedBackLlama";

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
};

std::string g_last_error;

void fail(const std::string &message) {
    g_last_error = message;
    __android_log_print(ANDROID_LOG_ERROR, TAG, "%s", message.c_str());
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_io_github_abdurazaaqmohammed_medback_LocalBackend_nativeLastError(JNIEnv *env, jclass) {
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jlong JNICALL
Java_io_github_abdurazaaqmohammed_medback_LocalBackend_nativeLoad(
        JNIEnv *env, jclass, jstring path, jint n_ctx, jint n_threads) {
    g_last_error.clear();
    const char *file = env->GetStringUTFChars(path, nullptr);
    if (file == nullptr) {
        fail("the model path could not be read");
        return 0;
    }
    llama_backend_init();

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;   // no GPU path in this build
    model_params.load_mode = LLAMA_LOAD_MODE_MMAP;  // the file stays on disk; the phone keeps its RAM
    llama_model *model = llama_model_load_from_file(file, model_params);
    env->ReleaseStringUTFChars(path, file);
    if (model == nullptr) {
        fail("the model file could not be loaded (wrong file, or not enough memory)");
        return 0;
    }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = (uint32_t) n_ctx;
    ctx_params.n_batch = (uint32_t) (n_ctx < 512 ? n_ctx : 512);
    ctx_params.n_threads = n_threads;
    ctx_params.n_threads_batch = n_threads;
    llama_context *ctx = llama_init_from_model(model, ctx_params);
    if (ctx == nullptr) {
        llama_model_free(model);
        fail("the context could not be created for " + std::to_string(n_ctx) + " tokens");
        return 0;
    }

    auto *session = new Session{model, ctx, llama_model_get_vocab(model)};
    return (jlong) session;
}

JNIEXPORT void JNICALL
Java_io_github_abdurazaaqmohammed_medback_LocalBackend_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *session = (Session *) handle;
    if (session == nullptr) return;
    if (session->ctx != nullptr) llama_free(session->ctx);
    if (session->model != nullptr) llama_model_free(session->model);
    delete session;
}

/**
 * One generation. Returns the whole text and, when a sink is given, hands each piece over as it is
 * produced so the screen can show it while the model is still writing.
 */
JNIEXPORT jstring JNICALL
Java_io_github_abdurazaaqmohammed_medback_LocalBackend_nativeGenerate(
        JNIEnv *env, jclass, jlong handle, jstring prompt, jint max_tokens,
        jfloat temperature, jfloat top_p, jint top_k, jobject sink) {
    auto *session = (Session *) handle;
    if (session == nullptr) {
        fail("the model is not loaded");
        return env->NewStringUTF("");
    }
    const char *text = env->GetStringUTFChars(prompt, nullptr);
    if (text == nullptr) {
        fail("the prompt could not be read");
        return env->NewStringUTF("");
    }
    const std::string prompt_text(text);
    env->ReleaseStringUTFChars(prompt, text);

    // Tokenise. The first call reports how many tokens are needed as a negative number.
    int32_t needed = -llama_tokenize(session->vocab, prompt_text.c_str(), (int32_t) prompt_text.size(),
                                     nullptr, 0, true, true);
    if (needed <= 0) {
        fail("the prompt could not be tokenised");
        return env->NewStringUTF("");
    }
    std::vector<llama_token> tokens((size_t) needed);
    if (llama_tokenize(session->vocab, prompt_text.c_str(), (int32_t) prompt_text.size(),
                       tokens.data(), (int32_t) tokens.size(), true, true) < 0) {
        fail("the prompt could not be tokenised");
        return env->NewStringUTF("");
    }

    if (llama_decode(session->ctx, llama_batch_get_one(tokens.data(), (int32_t) tokens.size())) != 0) {
        fail("the prompt did not fit the context");
        return env->NewStringUTF("");
    }

    llama_sampler *chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(chain, llama_sampler_init_top_k(top_k));
    llama_sampler_chain_add(chain, llama_sampler_init_top_p(top_p, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    jmethodID on_token = nullptr;
    jclass sink_class = nullptr;
    if (sink != nullptr) {
        sink_class = env->GetObjectClass(sink);
        on_token = env->GetMethodID(sink_class, "onToken", "(Ljava/lang/String;)V");
    }

    std::string out;
    for (int32_t i = 0; i < max_tokens; i++) {
        llama_token token = llama_sampler_sample(chain, session->ctx, -1);
        if (llama_vocab_is_eog(session->vocab, token)) break;

        char piece[256];
        int32_t length = llama_token_to_piece(session->vocab, token, piece, sizeof(piece), 0, true);
        if (length < 0) {
            std::vector<char> big((size_t) -length);
            length = llama_token_to_piece(session->vocab, token, big.data(), (int32_t) big.size(), 0, true);
            if (length > 0) out.append(big.data(), (size_t) length);
        } else if (length > 0) {
            out.append(piece, (size_t) length);
        }

        if (on_token != nullptr) {
            jstring piece_string = env->NewStringUTF(out.substr(out.size() - (size_t) (length > 0 ? length : 0)).c_str());
            env->CallVoidMethod(sink, on_token, piece_string);
            env->DeleteLocalRef(piece_string);
        }

        if (llama_decode(session->ctx, llama_batch_get_one(&token, 1)) != 0) {
            fail("generation stopped: the context is full");
            break;
        }
    }

    llama_sampler_free(chain);
    return env->NewStringUTF(out.c_str());
}

}  // extern "C"
