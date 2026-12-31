#include <jni.h>
#include <dlfcn.h>
#include "utils.h"
#include "../hooks/library_hooks.h"

extern "C" JNIEXPORT jlong JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeLoadHooks(
        JNIEnv *env, jclass, jlong namespace_handle, jstring cxx_path, jstring hooks_path) {
    if (!namespace_handle) {
        fail_linker(env, "Cannot access game namespace");
        return 0;
    }
    // 加载 cxx 库
    if (!open_library(env, namespace_handle, cxx_path, RTLD_NOW,
                      "Cannot load C++ runtime in game namespace"))
        return 0;
    // 加载 hooks
    void *hooks = open_library(env, namespace_handle, hooks_path, RTLD_NOW | RTLD_GLOBAL,
                               "Cannot load hooks in game namespace");
    if (!hooks) return 0;
    // 初始化 hooks
    auto initialize_game_hooks = reinterpret_cast<decltype(&anmican_initialize_game_hooks)>(
            dlsym(hooks, "anmican_initialize_game_hooks"));
    if (!initialize_game_hooks) {
        fail_linker(env, "Game hook initialization entry point missing", dlerror());
        return 0;
    }
    initialize_game_hooks(hooks, reinterpret_cast<android_namespace_t *>(namespace_handle),
                          android_dlopen_ext, dlclose);
    return (jlong) (uintptr_t) hooks;
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeSetBridge(
        JNIEnv *env, jclass, jlong hooks, jstring file, jstring apk_path) {
    auto map = reinterpret_cast<decltype(&anmican_set_native_bridge)>(
            dlsym(reinterpret_cast<void *>(hooks), "anmican_set_native_bridge"));
    if (!map) {
        fail_linker(env, "Native bridge hook missing", dlerror());
        return;
    }
    const char *source = env->GetStringUTFChars(file, nullptr);
    if (!source) return;
    const char *target = env->GetStringUTFChars(apk_path, nullptr);
    if (target) {
        map(source, target);
        env->ReleaseStringUTFChars(apk_path, target);
    }
    env->ReleaseStringUTFChars(file, source);
}
