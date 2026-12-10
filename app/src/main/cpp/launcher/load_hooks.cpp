#include <jni.h>
#include <dlfcn.h>
#include "utils.h"
#include "../hooks/library_hooks.h"

extern "C" JNIEXPORT jlong JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeLoadHooks(
        JNIEnv *env, jclass, jlong namespace_handle, jstring cxx_path, jstring hooks_path) {
    if (!namespace_handle) {
        fail_linker(env, "无法接入游戏命名空间");
        return 0;
    }
    // 加载 cxx 库
    if (!open_library(env, namespace_handle, cxx_path, RTLD_NOW,
                      "无法在游戏命名空间加载 C++ 运行库"))
        return 0;
    // 加载 hooks
    void *hooks = open_library(env, namespace_handle, hooks_path, RTLD_NOW | RTLD_GLOBAL,
                               "无法在游戏命名空间加载 hooks");
    if (!hooks) return 0;
    // 初始化 hooks
    auto initialize_game_hooks = reinterpret_cast<decltype(&anmican_initialize_game_hooks)>(
            dlsym(hooks, "anmican_initialize_game_hooks"));
    if (!initialize_game_hooks) {
        fail_linker(env, "无法找到游戏 hooks 初始化入口", dlerror());
        return 0;
    }
    initialize_game_hooks(hooks, reinterpret_cast<android_namespace_t *>(namespace_handle),
                          android_dlopen_ext, dlclose);
    return (jlong) (uintptr_t) hooks;
}
