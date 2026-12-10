#include "utils.h"
#include "../hooks/library_hooks.h"
#include <cstdint>

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeEnableVulkanRedirect(
        JNIEnv *env, jclass, jlong hooks_handle, jlong loader_handle) {
    void *hooks = (void *) (uintptr_t) hooks_handle;
    void *loader = (void *) (uintptr_t) loader_handle;
    // 启用 vulkan 重定向
    auto enable_vulkan_redirect = reinterpret_cast<decltype(&anmican_enable_vulkan_redirect)>(
            dlsym(hooks, "anmican_enable_vulkan_redirect"));
    if (!enable_vulkan_redirect) {
        fail_linker(env, "无法找到游戏 Vulkan 重定向入口", dlerror());
        return;
    }
    if (!enable_vulkan_redirect(loader)) {
        fail_linker(env, "无法安装游戏的 Vulkan 入口");
        return;
    }
    // dlopen 测试
    auto open_library = reinterpret_cast<decltype(&dlopen)>(dlsym(hooks, "dlopen"));
    if (!open_library) {
        fail_linker(env, "无法找到游戏 hooks 的 dlopen", dlerror());
        return;
    }
    auto open_ext = reinterpret_cast<decltype(&android_dlopen_ext)>(dlsym(hooks,
                                                                          "android_dlopen_ext"));
    if (!open_ext) {
        fail_linker(env, "无法找到游戏 hooks 的 android_dlopen_ext", dlerror());
        return;
    }
    const int flags = RTLD_NOW | RTLD_LOCAL;
    if (open_library("libvulkan.so", flags) != hooks ||
        open_ext("libvulkan.so", flags, nullptr) != hooks) {
        fail_linker(env, "打开 libvulkan.so 未返回游戏 Vulkan 入口");
    }
}
