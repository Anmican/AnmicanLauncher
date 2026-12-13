#include "jni_strings.h"

#include <dlfcn.h>

#define VK_USE_PLATFORM_ANDROID_KHR

#include "vulkan_capabilities.h"

#include <algorithm>
#include <memory>
#include <new>
#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace {
    namespace capabilities = vulkan_capabilities;

#define VK_PROC(name, instance) reinterpret_cast<PFN_##name>(gipa(instance, #name))
#define PROBE_CLASS "org/anmican/vulkan/VulkanProbe"

    struct Report {
        const char *failed_operation = nullptr;
        VkResult result = VK_SUCCESS;

        void fail(const char *operation, VkResult call_result) {
            failed_operation = operation;
            result = call_result;
        }
    };

    struct Device : Report {
        std::string name;
        uint32_t api = 0;
        uint32_t driver = 0;
        bool graphics_compute_queue = false;
        std::vector<VkExtensionProperties> extensions;
        std::vector<const char *> features;

        void feature(const char *name, VkBool32 value) {
            if (value == VK_TRUE) features.push_back(name);
        }
    };

    struct Caps : Report {
        uint32_t loader_api = 0;
        std::vector<VkExtensionProperties> extensions;
        std::vector<Device> devices;
    };

    template<typename T, size_t Count>
    void report_features(Device &report, const T &values,
                         const capabilities::Feature<T> (&checks)[Count]) {
        for (const auto &check: checks) {
            report.feature(check.name, values.*check.field);
        }
    }

    bool supports_version(uint32_t version, uint32_t minimum) {
        return VK_API_VERSION_VARIANT(version) == 0 && version >= minimum;
    }

    template<typename T>
    T vk_struct(VkStructureType type, void *next = nullptr) {
        T value{};
        value.sType = type;
        value.pNext = next;
        return value;
    }

    template<typename T, typename Enumerate>
    std::optional<std::vector<T>>
    enumerate(Enumerate query, const char *operation, Report &report) {
        constexpr int attempts = 3;
        for (int attempt = 0; attempt < attempts; ++attempt) {
            uint32_t count = 0;
            if (VkResult result = query(&count, nullptr); result != VK_SUCCESS) {
                if (result == VK_INCOMPLETE) continue;
                report.fail(operation, result);
                return std::nullopt;
            }
            std::vector<T> values(count);
            if (values.empty()) return values;
            if (VkResult result = query(&count, values.data()); result != VK_SUCCESS) {
                if (result == VK_INCOMPLETE) continue;
                report.fail(operation, result);
                return std::nullopt;
            }
            values.resize(count);
            return values;
        }
        report.fail(operation, VK_INCOMPLETE);
        return std::nullopt;
    }

    bool
    has_extension(const std::vector<VkExtensionProperties> &extensions, std::string_view name) {
        return std::ranges::any_of(extensions, [name](const VkExtensionProperties &extension) {
            return extension.extensionName == name;
        });
    }

    bool has_graphics_compute_queue(PFN_vkGetPhysicalDeviceQueueFamilyProperties get_queues,
                                    VkPhysicalDevice device) {
        uint32_t count = 0;
        get_queues(device, &count, nullptr);
        if (count == 0) return false;

        std::vector<VkQueueFamilyProperties> queues(count);
        get_queues(device, &count, queues.data());
        queues.resize(count);
        constexpr VkQueueFlags flags = VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT;
        return std::ranges::any_of(queues, [](const VkQueueFamilyProperties &queue) {
            return queue.queueCount > 0 &&
                   (queue.queueFlags & flags) == flags;
        });
    }

    void probe_extended_features(PFN_vkGetInstanceProcAddr gipa, VkInstance instance,
                                 VkPhysicalDevice device,
                                 Device &report) {
        const auto get_properties2 = VK_PROC(vkGetPhysicalDeviceProperties2, instance);
        if (!get_properties2) {
            report.failed_operation = "vkGetPhysicalDeviceProperties2";
            return;
        }

        auto driver = vk_struct<VkPhysicalDeviceDriverProperties>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES);
        auto properties = vk_struct<VkPhysicalDeviceProperties2>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2, &driver);
        get_properties2(device, &properties);
        report.driver = driver.driverID;

        const auto get_features2 = VK_PROC(vkGetPhysicalDeviceFeatures2, instance);
        if (!get_features2) {
            report.failed_operation = "vkGetPhysicalDeviceFeatures2";
            return;
        }

        capabilities::ExtensionFeatures extension_features;
        void *extension_chain = nullptr;
        for (const auto &extension: capabilities::device_extensions) {
            if (extension.prepend && has_extension(report.extensions, extension.name)) {
                extension_chain = extension.prepend(extension_features, extension_chain);
            }
        }

        auto features12 = vk_struct<VkPhysicalDeviceVulkan12Features>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, extension_chain);
        auto features11 = vk_struct<VkPhysicalDeviceVulkan11Features>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES, &features12);
        auto features2 = vk_struct<VkPhysicalDeviceFeatures2>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, &features11);
        get_features2(device, &features2);
        report_features(report, features11, capabilities::core11_features);
        report_features(report, features12, capabilities::core12_features);
        for (const auto &extension: capabilities::device_extensions) {
            if (extension.read) {
                report.feature(extension.feature_name, extension.read(extension_features));
            }
        }
    }

    void probe_device(PFN_vkGetInstanceProcAddr gipa, VkInstance instance, VkPhysicalDevice device,
                      Device &report, uint32_t instance_api) {
        const auto get_properties = VK_PROC(vkGetPhysicalDeviceProperties, instance);
        const auto get_queues = VK_PROC(vkGetPhysicalDeviceQueueFamilyProperties, instance);
        const auto enumerate_extensions = VK_PROC(vkEnumerateDeviceExtensionProperties, instance);
        if (!get_properties || !get_queues || !enumerate_extensions) {
            report.failed_operation = !get_properties ? "vkGetPhysicalDeviceProperties" :
                                      !get_queues ? "vkGetPhysicalDeviceQueueFamilyProperties" :
                                                    "vkEnumerateDeviceExtensionProperties";
            return;
        }

        VkPhysicalDeviceProperties properties{};
        get_properties(device, &properties);
        report.name = properties.deviceName;
        report.api = properties.apiVersion;

        auto extensions = enumerate<VkExtensionProperties>(
                [&](uint32_t *count, VkExtensionProperties *values) {
                    return enumerate_extensions(device, nullptr, count, values);
                }, "vkEnumerateDeviceExtensionProperties", report);
        if (!extensions) return;

        report.extensions = std::move(*extensions);
        report.graphics_compute_queue = has_graphics_compute_queue(get_queues, device);

        const auto get_features = VK_PROC(vkGetPhysicalDeviceFeatures, instance);
        if (!get_features) {
            report.failed_operation = "vkGetPhysicalDeviceFeatures";
            return;
        }
        VkPhysicalDeviceFeatures features{};
        get_features(device, &features);
        report_features(report, features, capabilities::basic_features);

        if (supports_version(instance_api, VK_API_VERSION_1_1) &&
            supports_version(report.api, VK_API_VERSION_1_2)) {
            probe_extended_features(gipa, instance, device, report);
        }
    }

    VkInstance create_probe_instance(PFN_vkGetInstanceProcAddr gipa, Caps &report) {
        const auto enumerate_version = VK_PROC(vkEnumerateInstanceVersion, VK_NULL_HANDLE);
        report.loader_api = VK_API_VERSION_1_0;
        if (enumerate_version) {
            if (VkResult result = enumerate_version(&report.loader_api); result != VK_SUCCESS) {
                report.fail("vkEnumerateInstanceVersion", result);
                return VK_NULL_HANDLE;
            }
        }
        const auto enumerate_extensions = VK_PROC(vkEnumerateInstanceExtensionProperties,
                                                  VK_NULL_HANDLE);
        const auto create_instance = VK_PROC(vkCreateInstance, VK_NULL_HANDLE);
        if (!enumerate_extensions || !create_instance) {
            report.failed_operation = !enumerate_extensions ? "vkEnumerateInstanceExtensionProperties" : "vkCreateInstance";
            return VK_NULL_HANDLE;
        }
        auto extensions = enumerate<VkExtensionProperties>(
                [&](uint32_t *count, VkExtensionProperties *values) {
                    return enumerate_extensions(nullptr, count, values);
                }, "vkEnumerateInstanceExtensionProperties", report);
        if (!extensions) return VK_NULL_HANDLE;

        report.extensions = std::move(*extensions);

        auto application = vk_struct<VkApplicationInfo>(VK_STRUCTURE_TYPE_APPLICATION_INFO);
        application.pApplicationName = "AnmicanLauncher Vulkan Probe";
        application.apiVersion = std::min(report.loader_api, VK_API_VERSION_1_2);
        auto info = vk_struct<VkInstanceCreateInfo>(VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO);
        info.pApplicationInfo = &application;
        VkInstance instance = VK_NULL_HANDLE;
        if (VkResult result = create_instance(&info, nullptr, &instance); result != VK_SUCCESS) {
            report.fail("vkCreateInstance", result);
            return VK_NULL_HANDLE;
        }
        return instance;
    }

    void probe_devices(PFN_vkGetInstanceProcAddr gipa, VkInstance instance, Caps &report) {
        const auto enumerate_devices = VK_PROC(vkEnumeratePhysicalDevices, instance);
        if (!enumerate_devices) {
            report.failed_operation = "vkEnumeratePhysicalDevices";
            return;
        }
        const auto devices = enumerate<VkPhysicalDevice>(
                [&](uint32_t *count, VkPhysicalDevice *values) {
                    return enumerate_devices(instance, count, values);
                }, "vkEnumeratePhysicalDevices", report);
        if (!devices) return;
        report.devices.reserve(devices->size());
        const auto instance_api = std::min(report.loader_api, VK_API_VERSION_1_2);
        for (const auto device: *devices) {
            probe_device(gipa, instance, device, report.devices.emplace_back(), instance_api);
        }
    }

    Caps probe_loader(void *loader) {
        Caps report;
        const auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(loader,
                                                                            "vkGetInstanceProcAddr"));
        if (!gipa) {
            report.failed_operation = "vkGetInstanceProcAddr";
            return report;
        }
        VkInstance instance = create_probe_instance(gipa, report);
        if (!instance) return report;

        const auto destroy_instance = VK_PROC(vkDestroyInstance, instance);
        if (!destroy_instance) {
            report.failed_operation = "vkDestroyInstance";
            return report;
        }
        const auto destroy = [destroy_instance](VkInstance value) {
            destroy_instance(value, nullptr);
        };
        const std::unique_ptr<VkInstance_T, decltype(destroy)> probe_instance(instance, destroy);
        probe_devices(gipa, probe_instance.get(), report);
        return report;
    }

    template<typename T, typename Name>
    jobjectArray to_java_names(JNIEnv *env, const std::vector<T> &values, Name name) {
        auto string_class = env->FindClass("java/lang/String");
        if (!string_class) return nullptr;
        const auto count = static_cast<jsize>(values.size());
        auto result = env->NewObjectArray(count, string_class, nullptr);
        env->DeleteLocalRef(string_class);
        if (!result) return nullptr;
        for (jsize i = 0; i < count; ++i) {
            auto value = env->NewStringUTF(name(values[i]));
            if (!value) return nullptr;
            env->SetObjectArrayElement(result, i, value);
            env->DeleteLocalRef(value);
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    }

    jobjectArray to_java_extensions(JNIEnv *env, const std::vector<VkExtensionProperties> &values) {
        return to_java_names(env, values, [](const auto &extension) { return extension.extensionName; });
    }

    jobjectArray to_java_devices(JNIEnv *env, const std::vector<Device> &devices) {
        auto device_class = env->FindClass(PROBE_CLASS "$Device");
        if (!device_class) return nullptr;
        auto init = env->GetMethodID(device_class, "<init>",
                                     "(Ljava/lang/String;IIZ[Ljava/lang/String;[Ljava/lang/String;Ljava/lang/String;I)V");
        if (!init) return nullptr;
        const auto count = static_cast<jsize>(devices.size());
        auto result = env->NewObjectArray(count, device_class, nullptr);
        if (!result) return nullptr;
        for (jsize i = 0; i < count; ++i) {
            const auto &device = devices[i];
            if (env->PushLocalFrame(8) != JNI_OK) return nullptr;
            auto entry = [&]() -> jobject {
                auto name = env->NewStringUTF(device.name.c_str());
                if (!name) return nullptr;
                auto extensions = to_java_extensions(env, device.extensions);
                if (!extensions) return nullptr;
                auto features = to_java_names(env, device.features, [](const char *feature) { return feature; });
                if (!features) return nullptr;
                auto failed_operation = device.failed_operation
                        ? env->NewStringUTF(device.failed_operation) : nullptr;
                if (env->ExceptionCheck()) return nullptr;
                return env->NewObject(device_class, init, name, static_cast<jint>(device.api),
                                      static_cast<jint>(device.driver),
                                      static_cast<jboolean>(device.graphics_compute_queue),
                                      extensions, features, failed_operation, static_cast<jint>(device.result));
            }();
            entry = env->PopLocalFrame(entry);
            if (!entry) return nullptr;
            env->SetObjectArrayElement(result, i, entry);
            env->DeleteLocalRef(entry);
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    }

    jobject to_java_report(JNIEnv *env, const Caps &report) {
        auto caps_class = env->FindClass(PROBE_CLASS "$Caps");
        if (!caps_class) return nullptr;
        auto init = env->GetMethodID(caps_class, "<init>",
                                     "(I[Ljava/lang/String;[L" PROBE_CLASS "$Device;Ljava/lang/String;I)V");
        if (!init) return nullptr;
        auto extensions = to_java_extensions(env, report.extensions);
        if (!extensions) return nullptr;
        auto devices = to_java_devices(env, report.devices);
        if (!devices) return nullptr;
        auto failed_operation = report.failed_operation
                ? env->NewStringUTF(report.failed_operation) : nullptr;
        if (env->ExceptionCheck()) return nullptr;
        return env->NewObject(caps_class, init, static_cast<jint>(report.loader_api),
                              extensions, devices, failed_operation, static_cast<jint>(report.result));
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_org_anmican_vulkan_VulkanProbe_nativeInspect(
        JNIEnv *env, jobject, jlong entry) try {
    return to_java_report(env, probe_loader(reinterpret_cast<void *>(entry)));
} catch (const std::bad_alloc &) {
    throw_native_out_of_memory(env);
    return nullptr;
}
