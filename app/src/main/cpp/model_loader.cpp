#include <jni.h>

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <sys/sysinfo.h>
#include <unistd.h>

#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <mutex>
#include <new>
#include <string>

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
    const int probe = open(path, O_RDONLY | O_CLOEXEC);
    if (probe >= 0) {
        const int saved_errno = errno;
        close(probe);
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
