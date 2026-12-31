#include <jni.h>

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <sys/sysinfo.h>
#include <unistd.h>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <limits>
#include <mutex>
#include <new>
#include <string>
#include <vector>

#include "llama.h"

/*
 * The published wrapper keeps its model and context in this private layout.
 * The first three fields are shared with that layout so its nativeComplete
 * entry point can be reused without copying model or prompt data. This bridge
 * owns allocation, release, and the duplicated FILE descriptor itself.
 */
struct WrapperLlamaCtx {
    llama_model *model;
    llama_context *ctx;
    int n_threads;
    FILE *file;
};

static_assert(offsetof(WrapperLlamaCtx, model) == 0, "wrapper model offset changed");
static_assert(offsetof(WrapperLlamaCtx, ctx) == sizeof(void *), "wrapper context offset changed");
static_assert(offsetof(WrapperLlamaCtx, n_threads) == 2 * sizeof(void *),
              "wrapper thread offset changed");

namespace {

using BackendInit = void (*)();
using ModelDefaultParams = llama_model_params (*)();
using ContextDefaultParams = llama_context_params (*)();
using LoadFilePtr = llama_model *(*)(FILE *, llama_model_params);
using InitFromModel = llama_context *(*)(llama_model *, llama_context_params);
using FreeContext = void (*)(llama_context *);
using FreeModel = void (*)(llama_model *);
using NativeComplete = jstring (*)(
        JNIEnv *, jobject, jlong, jstring, jstring, jint, jfloat, jfloat, jint, jint);
using ModelChatTemplate = const char *(*)(const llama_model *, const char *);
using ChatApplyTemplate = int32_t (*)(
        const char *, const llama_chat_message *, size_t, bool, char *, int32_t);
using GetMemory = llama_memory_t (*)(const llama_context *);
using MemoryClear = void (*)(llama_memory_t, bool);
using GetVocab = const llama_vocab *(*)(const llama_model *);
using VocabNTokens = int32_t (*)(const llama_vocab *);
using Tokenize = int32_t (*)(
        const llama_vocab *, const char *, int32_t, llama_token *, int32_t, bool, bool);
using TokenToPiece = int32_t (*)(
        const llama_vocab *, llama_token, char *, int32_t, int32_t, bool);
using VocabIsEog = bool (*)(const llama_vocab *, llama_token);
using BatchGetOne = llama_batch (*)(llama_token *, int32_t);
using Decode = int32_t (*)(llama_context *, llama_batch);
using GetLogitsIth = float *(*)(llama_context *, int32_t);
using ContextSize = uint32_t (*)(const llama_context *);
using SamplerInitGrammar = llama_sampler *(*)(const llama_vocab *, const char *, const char *);
using SamplerApply = void (*)(llama_sampler *, llama_token_data_array *);
using SamplerAccept = void (*)(llama_sampler *, llama_token);
using SamplerFree = void (*)(llama_sampler *);

struct NativeApi {
    void *llama = nullptr;
    void *jni = nullptr;
    BackendInit backend_init = nullptr;
    ModelDefaultParams model_default_params = nullptr;
    ContextDefaultParams context_default_params = nullptr;
    LoadFilePtr load_file_ptr = nullptr;
    InitFromModel init_from_model = nullptr;
    FreeContext free_context = nullptr;
    FreeModel free_model = nullptr;
    NativeComplete native_complete = nullptr;

    // Category completion uses the pinned C API directly. These are resolved
    // separately so a missing optional grammar does not prevent model loading.
    ModelChatTemplate model_chat_template = nullptr;
    ChatApplyTemplate chat_apply_template = nullptr;
    GetMemory get_memory = nullptr;
    MemoryClear memory_clear = nullptr;
    GetVocab get_vocab = nullptr;
    VocabNTokens vocab_n_tokens = nullptr;
    Tokenize tokenize = nullptr;
    TokenToPiece token_to_piece = nullptr;
    VocabIsEog vocab_is_eog = nullptr;
    BatchGetOne batch_get_one = nullptr;
    Decode decode = nullptr;
    GetLogitsIth get_logits_ith = nullptr;
    ContextSize context_size = nullptr;
    SamplerInitGrammar sampler_init_grammar = nullptr;
    SamplerApply sampler_apply = nullptr;
    SamplerAccept sampler_accept = nullptr;
    SamplerFree sampler_free = nullptr;
    bool category_api_ready = false;
    bool grammar_api_ready = false;
};

NativeApi api;
bool api_ready = false;
int api_error = 0;
std::once_flag api_once;
std::once_flag backend_once;

template <typename T>
bool resolve(void *handle, const char *name, T &target) {
    target = reinterpret_cast<T>(dlsym(handle, name));
    return target != nullptr;
}

void initializeApi() {
    api.llama = dlopen("libllama.so", RTLD_NOW | RTLD_GLOBAL);
    if (api.llama == nullptr) {
        api_error = errno;
        return;
    }
    api.jni = dlopen("libllama_jni.so", RTLD_NOW | RTLD_GLOBAL);
    if (api.jni == nullptr) {
        api_error = errno;
        return;
    }

    const bool resolved =
            resolve(api.llama, "llama_backend_init", api.backend_init) &&
            resolve(api.llama, "llama_model_default_params", api.model_default_params) &&
            resolve(api.llama, "llama_context_default_params", api.context_default_params) &&
            resolve(api.llama, "llama_model_load_from_file_ptr", api.load_file_ptr) &&
            resolve(api.llama, "llama_init_from_model", api.init_from_model) &&
            resolve(api.llama, "llama_free", api.free_context) &&
            resolve(api.llama, "llama_model_free", api.free_model) &&
            resolve(api.jni, "Java_dev_ffmpegkit_llama_LlamaJNI_nativeComplete",
                    api.native_complete);
    api_error = resolved ? 0 : EINVAL;
    api_ready = resolved;
    if (!resolved) {
        return;
    }

    // These APIs are present in the pinned llama.cpp library. Keep grammar
    // optional: if it is absent, the category path still requires the chat
    // template and applies the Kotlin category parser as its final gate.
    api.category_api_ready =
            resolve(api.llama, "llama_model_chat_template", api.model_chat_template) &&
            resolve(api.llama, "llama_chat_apply_template", api.chat_apply_template) &&
            resolve(api.llama, "llama_get_memory", api.get_memory) &&
            resolve(api.llama, "llama_memory_clear", api.memory_clear) &&
            resolve(api.llama, "llama_model_get_vocab", api.get_vocab) &&
            resolve(api.llama, "llama_vocab_n_tokens", api.vocab_n_tokens) &&
            resolve(api.llama, "llama_tokenize", api.tokenize) &&
            resolve(api.llama, "llama_token_to_piece", api.token_to_piece) &&
            resolve(api.llama, "llama_vocab_is_eog", api.vocab_is_eog) &&
            resolve(api.llama, "llama_batch_get_one", api.batch_get_one) &&
            resolve(api.llama, "llama_decode", api.decode) &&
            resolve(api.llama, "llama_get_logits_ith", api.get_logits_ith);
    // Context size is only an additional guard; decoding remains the final check.
    resolve(api.llama, "llama_n_ctx", api.context_size);
    api.grammar_api_ready =
            resolve(api.llama, "llama_sampler_init_grammar", api.sampler_init_grammar) &&
            resolve(api.llama, "llama_sampler_apply", api.sampler_apply) &&
            resolve(api.llama, "llama_sampler_accept", api.sampler_accept) &&
            resolve(api.llama, "llama_sampler_free", api.sampler_free);
}

NativeApi *getApi() {
    std::call_once(api_once, initializeApi);
    return api_ready ? &api : nullptr;
}

struct DiagnosticState {
    const char *stage = "none";
    int error = 0;
    const char *fallback_stage = "none";
    int fallback_error = 0;
    unsigned long long total_ram = 0;
    unsigned long long free_ram = 0;
};

std::mutex diagnostic_mutex;
DiagnosticState diagnostic;

void captureRamLocked() {
    struct sysinfo info {};
    if (sysinfo(&info) != 0) {
        return;
    }
    const unsigned long long unit = info.mem_unit == 0 ? 1 : info.mem_unit;
    diagnostic.total_ram = static_cast<unsigned long long>(info.totalram) * unit;
    diagnostic.free_ram = static_cast<unsigned long long>(info.freeram) * unit;
}

void resetDiagnostic() {
    std::lock_guard<std::mutex> lock(diagnostic_mutex);
    diagnostic = DiagnosticState{};
    captureRamLocked();
}

void recordPrimary(const char *stage, int error) {
    std::lock_guard<std::mutex> lock(diagnostic_mutex);
    diagnostic.stage = stage;
    diagnostic.error = error;
    captureRamLocked();
}

void recordFallback(const char *stage, int error) {
    std::lock_guard<std::mutex> lock(diagnostic_mutex);
    diagnostic.fallback_stage = stage;
    diagnostic.fallback_error = error;
    captureRamLocked();
}

std::string diagnosticText() {
    std::lock_guard<std::mutex> lock(diagnostic_mutex);
    char buffer[512];
    std::snprintf(
            buffer,
            sizeof(buffer),
            "stage=%s errno=%d fallback_stage=%s fallback_errno=%d "
            "total_ram_bytes=%llu free_ram_bytes=%llu",
            diagnostic.stage,
            diagnostic.error,
            diagnostic.fallback_stage,
            diagnostic.fallback_error,
            diagnostic.total_ram,
            diagnostic.free_ram);
    return std::string(buffer);
}

int probePathOpen(int fd) {
    // The path is used only for this native probe and is never returned or logged.
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
    FILE *probe = fopen(path, "rb");
    if (probe != nullptr) {
        const int saved_errno = errno;
        std::fclose(probe);
        errno = saved_errno;
        return 0;
    }
    return errno;
}

void closeFile(FILE *file) {
    if (file != nullptr) {
        std::fclose(file);
    }
}

std::string fromJString(JNIEnv *env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::string jsonEscape(const std::string &input) {
    static const char hex[] = "0123456789abcdef";
    std::string result;
    result.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '"': result += "\\\""; break;
            case '\\': result += "\\\\"; break;
            case '\n': result += "\\n"; break;
            case '\r': result += "\\r"; break;
            case '\t': result += "\\t"; break;
            case '\b': result += "\\b"; break;
            case '\f': result += "\\f"; break;
            default:
                if (c < 0x20) {
                    result += "\\u00";
                    result += hex[(c >> 4) & 0x0f];
                    result += hex[c & 0x0f];
                } else {
                    result += static_cast<char>(c);
                }
        }
    }
    return result;
}

jstring categoryResult(
        JNIEnv *env,
        const std::string &text,
        const char *error = nullptr,
        bool grammar_used = false) {
    std::string json = "{\"text\":\"" + jsonEscape(text) + "\"";
    if (error != nullptr) {
        json += ",\"error\":\"" + jsonEscape(error) + "\"";
    }
    json += ",\"grammar\":";
    json += grammar_used ? "true" : "false";
    json += "}";
    return env->NewStringUTF(json.c_str());
}

jstring categoryError(JNIEnv *env, const char *error) {
    return categoryResult(env, "", error, false);
}

bool buildCategoryPrompt(
        const NativeApi &native,
        const llama_model *model,
        const std::string &user,
        std::string &formatted) {
    const char *tmpl = native.model_chat_template(model, nullptr);
    // There is deliberately no plain-text fallback for category requests.
    if (tmpl == nullptr || tmpl[0] == '\0') {
        return false;
    }
    if (user.size() > 1024 * 1024 ||
        user.size() > static_cast<size_t>(std::numeric_limits<int32_t>::max() / 2)) {
        return false;
    }

    llama_chat_message messages[1] = {{"user", user.c_str()}};
    size_t initial_size = user.size() * 2 + 2048;
    if (initial_size > static_cast<size_t>(std::numeric_limits<int32_t>::max())) {
        return false;
    }
    std::vector<char> buffer(initial_size);
    for (int attempt = 0; attempt < 4; ++attempt) {
        const int32_t length = native.chat_apply_template(
                tmpl,
                messages,
                1,
                true,
                buffer.data(),
                static_cast<int32_t>(buffer.size()));
        if (length < 0) {
            return false;
        }
        if (static_cast<size_t>(length) < buffer.size()) {
            formatted.assign(buffer.data(), static_cast<size_t>(length));
            return true;
        }
        if (length == std::numeric_limits<int32_t>::max()) {
            return false;
        }
        buffer.resize(static_cast<size_t>(length) + 1);
    }
    return false;
}

bool tokenizeCategoryPrompt(
        const NativeApi &native,
        const llama_vocab *vocab,
        const std::string &text,
        std::vector<llama_token> &tokens) {
    if (text.size() > static_cast<size_t>(std::numeric_limits<int32_t>::max())) {
        return false;
    }
    int32_t count = native.tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            nullptr,
            0,
            true,
            true);
    if (count == std::numeric_limits<int32_t>::min()) {
        return false;
    }
    if (count < 0) {
        count = -count;
    }
    if (count <= 0) {
        return false;
    }
    tokens.resize(static_cast<size_t>(count));
    const int32_t written = native.tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            tokens.data(),
            count,
            true,
            true);
    if (written < 0 || written > count) {
        return false;
    }
    tokens.resize(static_cast<size_t>(written));
    return !tokens.empty();
}

bool tokenPiece(
        const NativeApi &native,
        const llama_vocab *vocab,
        llama_token token,
        std::string &piece) {
    std::vector<char> buffer(256);
    for (int attempt = 0; attempt < 3; ++attempt) {
        const int32_t length = native.token_to_piece(
                vocab,
                token,
                buffer.data(),
                static_cast<int32_t>(buffer.size()),
                0,
                true);
        if (length == std::numeric_limits<int32_t>::min()) {
            return false;
        }
        if (length < 0) {
            // token_to_piece returns the negative required size when the
            // supplied buffer is too small.
            const int32_t required = -length;
            if (required <= 0) {
                return false;
            }
            buffer.resize(static_cast<size_t>(required) + 1);
            continue;
        }
        if (static_cast<size_t>(length) < buffer.size()) {
            piece.assign(buffer.data(), static_cast<size_t>(length));
            return true;
        }
        if (length == std::numeric_limits<int32_t>::max()) {
            return false;
        }
        buffer.resize(static_cast<size_t>(length) + 1);
    }
    return false;
}

struct GrammarGuard {
    const NativeApi *native;
    llama_sampler *sampler;

    ~GrammarGuard() {
        if (sampler != nullptr && native->sampler_free != nullptr) {
            native->sampler_free(sampler);
        }
    }
};

bool sampleCategoryToken(
        const NativeApi &native,
        llama_context *ctx,
        const llama_vocab *vocab,
        llama_sampler *grammar,
        llama_token &token) {
    const float *logits = native.get_logits_ith(ctx, -1);
    const int32_t count = native.vocab_n_tokens(vocab);
    if (logits == nullptr || count <= 0) {
        return false;
    }

    std::vector<llama_token_data> candidates(static_cast<size_t>(count));
    for (int32_t i = 0; i < count; ++i) {
        candidates[static_cast<size_t>(i)] = llama_token_data{i, logits[i], 0.0f};
    }
    llama_token_data_array current = {
            candidates.data(),
            candidates.size(),
            -1,
            false
    };
    if (grammar != nullptr) {
        native.sampler_apply(grammar, &current);
    }

    bool any_valid = false;
    for (size_t i = 0; i < current.size; ++i) {
        if (current.data[i].logit != -INFINITY && !std::isnan(current.data[i].logit)) {
            any_valid = true;
            break;
        }
    }
    if (!any_valid) {
        return false;
    }

    // Greedy selection after the grammar mask gives deterministic category
    // replies and avoids the wrapper's sampling/acceptance double-advance.
    size_t selected = 0;
    for (size_t i = 1; i < current.size; ++i) {
        if (current.data[i].logit > current.data[selected].logit) {
            selected = i;
        }
    }
    if (current.data[selected].logit == -INFINITY ||
        std::isnan(current.data[selected].logit)) {
        return false;
    }
    token = current.data[selected].id;
    if (grammar != nullptr) {
        native.sampler_accept(grammar, token);
    }
    return true;
}

jstring completeCategory(
        JNIEnv *env,
        NativeApi *native,
        WrapperLlamaCtx *handle,
        jstring prompt,
        jstring grammar,
        jint max_tokens) {
    try {
        if (!native->category_api_ready) {
            return categoryError(env, "category_inference_unavailable");
        }
        if (max_tokens <= 0 || max_tokens > 128) {
            return categoryError(env, "invalid_reply_limit");
        }
        const std::string user = fromJString(env, prompt);
        const std::string grammar_text = fromJString(env, grammar);
        if (grammar_text.empty()) {
            return categoryError(env, "grammar_missing");
        }

        std::string formatted;
        if (!buildCategoryPrompt(*native, handle->model, user, formatted)) {
            return categoryError(env, "chat_template_unavailable");
        }
        const llama_vocab *vocab = native->get_vocab(handle->model);
        if (vocab == nullptr) {
            return categoryError(env, "vocabulary_unavailable");
        }
        std::vector<llama_token> tokens;
        if (!tokenizeCategoryPrompt(*native, vocab, formatted, tokens)) {
            return categoryError(env, "prompt_tokenization_failed");
        }
        if (native->context_size != nullptr) {
            const uint32_t capacity = native->context_size(handle->ctx);
            if (capacity == 0 ||
                tokens.size() + static_cast<size_t>(max_tokens) > capacity) {
                return categoryError(env, "context_too_small");
            }
        }

        llama_memory_t memory = native->get_memory(handle->ctx);
        if (memory == nullptr) {
            return categoryError(env, "context_memory_unavailable");
        }
        native->memory_clear(memory, true);

        llama_sampler *grammar_sampler = nullptr;
        bool grammar_used = false;
        if (native->grammar_api_ready) {
            grammar_sampler = native->sampler_init_grammar(
                    vocab,
                    grammar_text.c_str(),
                    "root");
            if (grammar_sampler == nullptr) {
                return categoryError(env, "grammar_invalid");
            }
            grammar_used = true;
        }
        GrammarGuard grammar_guard{native, grammar_sampler};

        llama_batch batch = native->batch_get_one(
                tokens.data(),
                static_cast<int32_t>(tokens.size()));
        if (native->decode(handle->ctx, batch) != 0) {
            return categoryError(env, "decode_failed");
        }

        std::string output;
        for (int32_t generated = 0; generated < max_tokens; ++generated) {
            llama_token token = LLAMA_TOKEN_NULL;
            if (!sampleCategoryToken(*native, handle->ctx, vocab, grammar_sampler, token)) {
                return categoryError(env, "sampling_failed");
            }
            if (native->vocab_is_eog(vocab, token)) {
                break;
            }
            std::string piece;
            if (!tokenPiece(*native, vocab, token, piece)) {
                return categoryError(env, "token_decode_failed");
            }
            if (piece.empty()) {
                break;
            }
            output += piece;
            if (output.size() > 8192) {
                return categoryError(env, "reply_too_long");
            }
            if (generated + 1 < max_tokens) {
                llama_batch next = native->batch_get_one(&token, 1);
                if (native->decode(handle->ctx, next) != 0) {
                    return categoryError(env, "decode_failed");
                }
            }
        }
        return categoryResult(env, output, nullptr, grammar_used);
    } catch (...) {
        // Do not let C++ exceptions or model text cross the JNI boundary.
        return categoryError(env, "inference_failed");
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeLoadModel(
        JNIEnv *, jobject, jint fd, jint nCtx, jint nThreads, jint nGpuLayers) {
    resetDiagnostic();
    const int path_error = probePathOpen(fd);
    recordPrimary("path_open", path_error);

    NativeApi *native = getApi();
    if (native == nullptr) {
        recordFallback("native_init", api_error);
        return 0;
    }
    if (nCtx <= 0 || nThreads <= 0) {
        recordFallback("config", EINVAL);
        return 0;
    }

    std::call_once(backend_once, native->backend_init);

    const int duplicate = dup(fd);
    if (duplicate < 0) {
        recordFallback("dup", errno);
        return 0;
    }
    if (fcntl(duplicate, F_SETFD, FD_CLOEXEC) != 0) {
        const int error = errno;
        close(duplicate);
        recordFallback("fd_cloexec", error);
        return 0;
    }

    FILE *file = fdopen(duplicate, "rb");
    if (file == nullptr) {
        const int error = errno;
        close(duplicate);
        recordFallback("fdopen", error);
        return 0;
    }

    auto *handle = new (std::nothrow) WrapperLlamaCtx{};
    if (handle == nullptr) {
        closeFile(file);
        recordFallback("allocate", ENOMEM);
        return 0;
    }
    handle->file = file;
    handle->n_threads = nThreads;

    llama_model_params model_params = native->model_default_params();
    model_params.n_gpu_layers = nGpuLayers;
    errno = 0;
    handle->model = native->load_file_ptr(file, model_params);
    const int model_error = errno;
    if (handle->model == nullptr) {
        recordFallback("model_load", model_error);
        closeFile(file);
        delete handle;
        return 0;
    }

    llama_context_params context_params = native->context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(nCtx);
    context_params.n_threads = nThreads;
    context_params.n_threads_batch = nThreads;
    errno = 0;
    handle->ctx = native->init_from_model(handle->model, context_params);
    const int context_error = errno;
    if (handle->ctx == nullptr) {
        recordFallback("context_create", context_error);
        native->free_model(handle->model);
        closeFile(file);
        delete handle;
        return 0;
    }

    recordFallback("ok", 0);
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jstring JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeComplete(
        JNIEnv *env,
        jobject,
        jlong handle_value,
        jstring prompt,
        jstring system_prompt,
        jint max_tokens,
        jfloat temperature,
        jfloat top_p,
        jint top_k,
        jint seed) {
    NativeApi *native = getApi();
    auto *handle = reinterpret_cast<WrapperLlamaCtx *>(handle_value);
    if (native == nullptr || handle == nullptr || handle->ctx == nullptr) {
        return env->NewStringUTF("{\"error\":\"model_not_loaded\"}");
    }
    return native->native_complete(
            env,
            nullptr,
            handle_value,
            prompt,
            system_prompt,
            max_tokens,
            temperature,
            top_p,
            top_k,
            seed);
}

JNIEXPORT jstring JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeCompleteCategory(
        JNIEnv *env,
        jobject,
        jlong handle_value,
        jstring prompt,
        jstring grammar,
        jint max_tokens) {
    NativeApi *native = getApi();
    auto *handle = reinterpret_cast<WrapperLlamaCtx *>(handle_value);
    if (native == nullptr || handle == nullptr || handle->ctx == nullptr || handle->model == nullptr) {
        return categoryError(env, "model_not_loaded");
    }
    return completeCategory(env, native, handle, prompt, grammar, max_tokens);
}

JNIEXPORT void JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeReleaseModel(
        JNIEnv *, jobject, jlong handle_value) {
    auto *handle = reinterpret_cast<WrapperLlamaCtx *>(handle_value);
    if (handle == nullptr) {
        return;
    }
    NativeApi *native = getApi();
    if (native == nullptr) {
        return;
    }
    if (handle->ctx != nullptr) {
        native->free_context(handle->ctx);
    }
    if (handle->model != nullptr) {
        native->free_model(handle->model);
    }
    closeFile(handle->file);
    delete handle;
}

JNIEXPORT jstring JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_nativeLastDiagnostic(
        JNIEnv *env, jobject) {
    return env->NewStringUTF(diagnosticText().c_str());
}

} // extern "C"
