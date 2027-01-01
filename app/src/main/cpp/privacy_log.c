#include <dlfcn.h>
#include <jni.h>

/*
 * llama.cpp exposes llama_log_set as public C API. Resolve it at runtime so this
 * small shim does not need the library's headers or link-time AAR symbols.
 * A no-op callback covers both llama.cpp and ggml loggers.
 */
typedef void (*LogCallback)(int level, const char *text, void *user_data);
typedef void (*LogSetFunction)(LogCallback callback, void *user_data);

static void discard_log(int level, const char *text, void *user_data) {
    (void) level;
    (void) text;
    (void) user_data;
}

JNIEXPORT jboolean JNICALL
Java_io_github_kissoreo_paiseledger_data_local_LocalModelManager_disableNativeLogging(
        JNIEnv *env, jobject instance) {
    (void) env;
    (void) instance;

    void *handle = dlopen("libllama.so", RTLD_NOW | RTLD_LOCAL);
    if (handle == NULL) {
        return JNI_FALSE;
    }
    LogSetFunction set_log_callback = (LogSetFunction) dlsym(handle, "llama_log_set");
    if (set_log_callback == NULL) {
        dlclose(handle);
        return JNI_FALSE;
    }
    set_log_callback(discard_log, NULL);
    dlclose(handle);
    return JNI_TRUE;
}
