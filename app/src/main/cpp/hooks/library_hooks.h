#pragma once

#include <android/dlext.h>
#include <dlfcn.h>

extern "C" {
__attribute__((visibility("default")))
void anmican_initialize_game_hooks(void *hooks_handle, android_namespace_t *game_namespace,
                                   decltype(&android_dlopen_ext) system_dlopen_ext,
                                   decltype(&dlclose) system_dlclose);

__attribute__((visibility("default")))
void anmican_set_native_bridge(const char *file, const char *apk_path);

// Called from the game startup thread before the JVM is launched.
__attribute__((visibility("default")))
int anmican_enable_vulkan_redirect(void *loader_handle);
}
