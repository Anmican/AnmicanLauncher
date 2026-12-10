#include "utils.h"
#include "log.h"
#include <android/dlext.h>
#include <dlfcn.h>

void fail_linker(JNIEnv *env, const char *message, const char *detail) {
    LOGE("%s%s%s", message, detail ? ": " : "", detail ? detail : "");
    if (!env->ExceptionCheck()) {
        if (auto error = env->FindClass("java/lang/IllegalStateException")) {
            env->ThrowNew(error, message);
        }
    }
}

void *open_library(JNIEnv *env, jlong namespace_handle, jstring path, int flags,
                   const char *error_message) {
    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = reinterpret_cast<android_namespace_t *>(namespace_handle);
    const char *file = env->GetStringUTFChars(path, nullptr);
    if (!file) return nullptr;
    void *handle = android_dlopen_ext(file, flags, &info);
    const char *detail = handle ? nullptr : dlerror();
    env->ReleaseStringUTFChars(path, file);
    if (!handle) fail_linker(env, error_message, detail);
    return handle;
}
