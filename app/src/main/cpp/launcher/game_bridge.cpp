#include "utils.h"
#include "../bridge/bridge.h"
#include <atomic>
#include <dlfcn.h>

namespace {
    std::atomic<ReadScreen> reader{nullptr};
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_loadBridge(
        JNIEnv *env, jclass, jlong namespace_handle, jstring path) {
    void *library = open_library(env, namespace_handle, path, RTLD_NOW | RTLD_LOCAL,
                                 "Cannot load Game Bridge in game namespace");
    if (!library) return;
    auto bind = reinterpret_cast<decltype(&anmican_bind_bridge)>(
            dlsym(library, "anmican_bind_bridge"));
    if (!bind) {
        fail_linker(env, "Game Bridge binding missing", dlerror());
        return;
    }
    reader.store(bind());
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_readScreen(JNIEnv *env, jclass) {
    auto read = reader.load();
    return read ? read(env) : nullptr;
}
