#include "utils.h"
#include <dlfcn.h>

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeInitializeSdl(
        JNIEnv *env, jclass, jlong namespace_handle, jstring path) {
    void *sdl = open_library(env, namespace_handle, path, RTLD_NOW | RTLD_GLOBAL,
                             "Could not load SDL in game namespace");
    if (!sdl) return;
    // 手动调用 JNI_OnLoad
    using OnLoad = jint (*)(JavaVM *, void *);
    auto on_load = reinterpret_cast<OnLoad>(dlsym(sdl, "JNI_OnLoad"));
    if (!on_load) {
        fail_linker(env, "Could not find SDL JNI_OnLoad", dlerror());
        return;
    }
    JavaVM *art = nullptr;
    if (env->GetJavaVM(&art) != JNI_OK || on_load(art, nullptr) != JNI_VERSION_1_4) {
        fail_linker(env, "Could not register SDL with ART");
    }
}
