#include "library_hooks.h"
#include "log.h"
#include "vulkan_dispatch.h"
#include <atomic>
#include <cstring>
#include <string>
#include <string_view>

namespace {
    // Populated once before creating the JVM, then read-only.
    std::string bridge_root;
    std::string apk_root;
    void *hooks_handle_;
    std::atomic<void *> vulkan_entry{nullptr};
    android_namespace_t *game_namespace_;
    decltype(&android_dlopen_ext) system_dlopen_ext_;
    decltype(&dlclose) system_dlclose_;

    void *open_library(const char *path, int flags, const android_dlextinfo *info) {
        const char *slash = path ? std::strrchr(path, '/') : nullptr;
        const char *name = slash ? slash + 1 : path;
        void *entry = vulkan_entry.load();
        if (entry && name && std::strcmp(name, "libvulkan.so") == 0) {
            LOGI("[vulkan] loader request %s -> game Vulkan entry=%p", path, entry);
            return entry;
        }
        if (path && !bridge_root.empty() && std::string_view(path).find(bridge_root) == 0) {
            const std::string_view relative(path + bridge_root.size());
            if (relative.find("..") == std::string_view::npos && system_dlopen_ext_) {
                const auto target = apk_root + std::string(relative);
                return system_dlopen_ext_(target.c_str(), flags, info);
            }
        }
        return system_dlopen_ext_ ? system_dlopen_ext_(path, flags, info) : nullptr;
    }
}

extern "C" __attribute__((visibility("default")))
void *android_dlopen_ext(const char *path, int flags, const android_dlextinfo *info) {
    return open_library(path, flags, info);
}

// Redirected opens borrow a process-lifetime reference shared by SDL and LWJGL.
extern "C" __attribute__((visibility("default")))
int dlclose(void *handle) {
    if (handle && handle == vulkan_entry.load()) return 0;
    return system_dlclose_ ? system_dlclose_(handle) : -1;
}

// A call from JIT code has no caller .so for Bionic to identify.
extern "C" __attribute__((visibility("default")))
void *dlopen(const char *path, int flags) {
    if (!game_namespace_) {
        LOGE("Library namespace is not initialized");
        return nullptr;
    }
    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = game_namespace_;
    void *handle = open_library(path, flags, &info);
    LOGD("[namespace] dlopen(%s)=%p in game namespace", path ? path : "<main>", handle);
    return handle;
}

void anmican_initialize_game_hooks(void *hooks_handle, android_namespace_t *game_namespace,
                                   decltype(&android_dlopen_ext) system_dlopen_ext,
                                   decltype(&dlclose) system_dlclose) {
    hooks_handle_ = hooks_handle;
    game_namespace_ = game_namespace;
    system_dlopen_ext_ = system_dlopen_ext;
    system_dlclose_ = system_dlclose;
}

void anmican_set_native_bridge(const char *file, const char *apk_path) {
    bridge_root = file;
    apk_root = apk_path;
}

// 开启 vulkan 转发
int anmican_enable_vulkan_redirect(void *loader_handle) {
    if (!loader_handle || !hooks_handle_ || vulkan_entry.load()) return 0;
    if (!bind_vulkan_proc_addr(loader_handle)) return 0;

    // 将 hooks 设置为 libvulkan.so 的句柄
    vulkan_entry.store(hooks_handle_);
    return 1;
}
