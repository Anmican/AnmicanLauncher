#include "jni_strings.h"

#include <adrenotools/driver.h>
#include <android/log.h>
#include <android/dlext.h>
#include <dlfcn.h>

#include <new>
#include <string>

namespace {
    constexpr auto log_tag = "AnmicanLauncher/Vulkan";
    constexpr int open_flags = RTLD_NOW | RTLD_LOCAL;

    bool has_loader_entry_points(void *loader) {
        return loader && dlsym(loader, "vkGetInstanceProcAddr") &&
               dlsym(loader, "vkGetDeviceProcAddr");
    }

    void throw_loader_error(JNIEnv *env, const char *message) {
        const char *detail = dlerror();
        __android_log_print(ANDROID_LOG_ERROR, log_tag, "%s%s%s", message,
                            detail ? ": " : "", detail ? detail : "");
        if (auto error = env->FindClass("java/lang/IllegalStateException")) {
            env->ThrowNew(error, message);
        }
    }

    void *open_custom_driver(JNIEnv *env, jstring hook_search_path, jstring driver_dir,
                             jstring driver_name) {
        const JniUtfChars hooks(env, hook_search_path);
        if (!hooks.get()) return nullptr;
        const JniUtfChars drivers(env, driver_dir);
        if (!drivers.get()) return nullptr;
        const JniUtfChars name(env, driver_name);
        if (!name.get()) return nullptr;

        std::string driver_path = drivers.get();
        if (driver_path.empty() || driver_path.back() != '/') driver_path += '/';

        void *loader = adrenotools_open_libvulkan_no_fallback(
                open_flags, ADRENOTOOLS_DRIVER_CUSTOM, nullptr, hooks.get(),
                driver_path.c_str(), name.get(), nullptr, nullptr);
        if (!has_loader_entry_points(loader)) {
            throw_loader_error(env, "adrenotools returned no usable Vulkan loader");
            return nullptr;
        }
        return loader;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_anmican_vulkan_VulkanRuntime_nativeOpenDriver(
        JNIEnv *env, jobject, jlong namespace_handle,
        jstring hook_search_path, jstring driver_dir, jstring driver_name) try {
    if (hook_search_path) {
        return reinterpret_cast<jlong>(open_custom_driver(env, hook_search_path, driver_dir,
                                                          driver_name));
    }

    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = reinterpret_cast<struct android_namespace_t *>(namespace_handle);
    void *loader = namespace_handle
                   ? android_dlopen_ext("libvulkan.so", open_flags, &info)
                   : dlopen("libvulkan.so", open_flags);
    if (!has_loader_entry_points(loader)) {
        throw_loader_error(env, "System Vulkan loader unavailable or missing required entry points");
        if (loader) dlclose(loader);
        return 0;
    }
    // Keep the loader alive for the process, including later game consumers.
    return reinterpret_cast<jlong>(loader);
} catch (const std::bad_alloc &) {
    throw_native_out_of_memory(env);
    return 0;
}
