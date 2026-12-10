#include "jni_strings.h"

#include <dlfcn.h>

#define VK_USE_PLATFORM_ANDROID_KHR

#include "vulkan_requirements.h"

#include <algorithm>
#include <iterator>
#include <memory>
#include <new>
#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace {
    namespace baseline = vulkan_requirements;

#define VK_PROC(name, instance) reinterpret_cast<PFN_##name>(gipa(instance, #name))
#define PROBE_CLASS "org/anmican/vulkan/VulkanProbe"

    struct Requirement {
        const char *name;
        const char *kind;
        bool required;
        bool supported;
    };

    struct Report {
        std::string device;
        std::string api;
        std::string driver;
        std::string error;
        std::vector<Requirement> requirements;

        void add(const char *kind, const char *name, bool supported, bool required = true) {
            requirements.push_back({name, kind, required, supported});
        }

        void feature(const char *name, VkBool32 value, bool required = true) {
            add("feature", name, value == VK_TRUE, required);
        }

        void fail(const char *operation, VkResult result) {
            error = std::string(operation) + " 失败（VkResult " + std::to_string(result) + "）";
        }

        bool passed() const {
            return error.empty() && std::ranges::none_of(requirements, [](const Requirement &item) {
                return item.required && !item.supported;
            });
        }
    };

    template<typename T, size_t Count>
    void
    report_features(Report &report, const T &values, const baseline::Feature<T> (&checks)[Count]) {
        for (const auto &check: checks) {
            report.feature(check.name, values.*check.field, check.required);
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
        return std::ranges::any_of(queues, [](const VkQueueFamilyProperties &queue) {
            return queue.queueCount > 0 &&
                   (queue.queueFlags & baseline::queue_flags) == baseline::queue_flags;
        });
    }

    void probe_extended_features(PFN_vkGetInstanceProcAddr gipa, VkInstance instance,
                                 VkPhysicalDevice device,
                                 const std::vector<VkExtensionProperties> &extensions,
                                 Report &report) {
        const auto get_properties2 = VK_PROC(vkGetPhysicalDeviceProperties2, instance);
        if (!get_properties2) {
            report.error = "loader 缺少 vkGetPhysicalDeviceProperties2";
            return;
        }

        auto driver = vk_struct<VkPhysicalDeviceDriverProperties>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES);
        auto properties = vk_struct<VkPhysicalDeviceProperties2>(
                VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2, &driver);
        get_properties2(device, &properties);
        report.driver = std::to_string(driver.driverID);

        const auto get_features2 = VK_PROC(vkGetPhysicalDeviceFeatures2, instance);
        if (!get_features2) {
            report.error = "loader 缺少 vkGetPhysicalDeviceFeatures2";
            return;
        }

        baseline::ExtensionFeatures extension_features;
        void *extension_chain = nullptr;
        for (const auto &extension: baseline::device_extensions) {
            if (extension.prepend && has_extension(extensions, extension.name)) {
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
        report_features(report, features11, baseline::core11_features);
        report_features(report, features12, baseline::core12_features);
        for (const auto &extension: baseline::device_extensions) {
            if (extension.read) {
                report.feature(extension.feature_name, extension.read(extension_features),
                               extension.required);
            }
        }
    }

    void probe_device(PFN_vkGetInstanceProcAddr gipa, VkInstance instance, VkPhysicalDevice device,
                      Report &report) {
        const auto get_properties = VK_PROC(vkGetPhysicalDeviceProperties, instance);
        const auto get_queues = VK_PROC(vkGetPhysicalDeviceQueueFamilyProperties, instance);
        const auto enumerate_extensions = VK_PROC(vkEnumerateDeviceExtensionProperties, instance);
        if (!get_properties || !get_queues || !enumerate_extensions) {
            report.error = "loader 缺少物理设备查询入口";
            return;
        }

        VkPhysicalDeviceProperties properties{};
        get_properties(device, &properties);
        report.device = properties.deviceName;
        const auto version = properties.apiVersion;
        report.api = std::to_string(VK_API_VERSION_MAJOR(version)) + "." +
                     std::to_string(VK_API_VERSION_MINOR(version)) + "." +
                     std::to_string(VK_API_VERSION_PATCH(version));
        report.add("api", baseline::device_api.name,
                   supports_version(version, baseline::device_api.version));

        const auto extensions = enumerate<VkExtensionProperties>(
                [&](uint32_t *count, VkExtensionProperties *values) {
                    return enumerate_extensions(device, nullptr, count, values);
                }, "vkEnumerateDeviceExtensionProperties", report);
        if (!extensions) return;

        for (const auto &extension: baseline::device_extensions) {
            // Optional extensions are represented by their feature row.
            if (extension.required)
                report.add("extension", extension.name, has_extension(*extensions, extension.name));
        }
        report.add("queue", "同一队列族支持图形与计算",
                   has_graphics_compute_queue(get_queues, device));

        const auto get_features = VK_PROC(vkGetPhysicalDeviceFeatures, instance);
        if (!get_features) {
            report.error = "loader 缺少 vkGetPhysicalDeviceFeatures";
            return;
        }
        VkPhysicalDeviceFeatures features{};
        get_features(device, &features);
        report_features(report, features, baseline::basic_features);

        if (supports_version(version, VK_API_VERSION_1_2)) {
            probe_extended_features(gipa, instance, device, *extensions, report);
        }
    }

    VkInstance create_probe_instance(PFN_vkGetInstanceProcAddr gipa, Report &report) {
        const auto enumerate_version = VK_PROC(vkEnumerateInstanceVersion, VK_NULL_HANDLE);
        uint32_t loader_api = VK_API_VERSION_1_0;
        if (enumerate_version) {
            if (VkResult result = enumerate_version(&loader_api); result != VK_SUCCESS) {
                report.fail("vkEnumerateInstanceVersion", result);
                return VK_NULL_HANDLE;
            }
        }
        const bool can_create = supports_version(loader_api, baseline::loader_api.version);
        report.add("api", baseline::loader_api.name, can_create);
        if (!can_create) return VK_NULL_HANDLE;

        const auto enumerate_extensions = VK_PROC(vkEnumerateInstanceExtensionProperties,
                                                  VK_NULL_HANDLE);
        const auto create_instance = VK_PROC(vkCreateInstance, VK_NULL_HANDLE);
        if (!enumerate_extensions || !create_instance) {
            report.error = "loader 缺少实例创建或扩展查询入口";
            return VK_NULL_HANDLE;
        }
        const auto extensions = enumerate<VkExtensionProperties>(
                [&](uint32_t *count, VkExtensionProperties *values) {
                    return enumerate_extensions(nullptr, count, values);
                }, "vkEnumerateInstanceExtensionProperties", report);
        if (!extensions) return VK_NULL_HANDLE;

        const char *enabled_extensions[std::size(baseline::instance_extensions)];
        uint32_t extension_count = 0;
        for (const auto &extension: baseline::instance_extensions) {
            const bool supported = has_extension(*extensions, extension.name);
            report.add("extension", extension.name, supported);
            if (supported &&
                (!extension.dependency || has_extension(*extensions, extension.dependency))) {
                enabled_extensions[extension_count++] = extension.name;
            }
        }

        auto application = vk_struct<VkApplicationInfo>(VK_STRUCTURE_TYPE_APPLICATION_INFO);
        application.pApplicationName = "AnmicanLauncher Vulkan Probe";
        application.apiVersion = VK_API_VERSION_1_2;
        auto info = vk_struct<VkInstanceCreateInfo>(VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO);
        info.pApplicationInfo = &application;
        info.enabledExtensionCount = extension_count;
        info.ppEnabledExtensionNames = enabled_extensions;
        VkInstance instance = VK_NULL_HANDLE;
        if (VkResult result = create_instance(&info, nullptr, &instance); result != VK_SUCCESS) {
            report.fail("vkCreateInstance", result);
            return VK_NULL_HANDLE;
        }
        return instance;
    }

    void probe_devices(PFN_vkGetInstanceProcAddr gipa, VkInstance instance, Report &report) {
        const auto enumerate_devices = VK_PROC(vkEnumeratePhysicalDevices, instance);
        if (!enumerate_devices) {
            report.error = "loader 缺少 vkEnumeratePhysicalDevices";
            return;
        }
        const auto devices = enumerate<VkPhysicalDevice>(
                [&](uint32_t *count, VkPhysicalDevice *values) {
                    return enumerate_devices(instance, count, values);
                }, "vkEnumeratePhysicalDevices", report);
        if (!devices) return;
        if (devices->empty()) {
            report.error = "loader 未报告物理设备";
            return;
        }

        const Report instance_report = report;
        for (size_t index = 0; index < devices->size(); ++index) {
            Report candidate = instance_report;
            probe_device(gipa, instance, (*devices)[index], candidate);
            if (candidate.passed()) {
                report = std::move(candidate);
                return;
            }
            if (index == 0) report = std::move(candidate);
        }
    }

    Report probe_loader(void *loader) {
        Report report;
        const auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(loader,
                                                                            "vkGetInstanceProcAddr"));
        if (!gipa) {
            report.error = "loader 缺少 vkGetInstanceProcAddr";
            return report;
        }
        VkInstance instance = create_probe_instance(gipa, report);
        if (!instance) return report;

        const auto destroy_instance = VK_PROC(vkDestroyInstance, instance);
        if (!destroy_instance) {
            report.error = "loader 缺少 vkDestroyInstance";
            return report;
        }
        const auto destroy = [destroy_instance](VkInstance value) {
            destroy_instance(value, nullptr);
        };
        const std::unique_ptr<VkInstance_T, decltype(destroy)> probe_instance(instance, destroy);
        probe_devices(gipa, probe_instance.get(), report);
        return report;
    }

    jobject to_java_report(JNIEnv *env, const Report &report) {
        auto caps_class = env->FindClass(PROBE_CLASS "$Caps");
        if (!caps_class) return nullptr;
        auto caps_init = env->GetMethodID(caps_class, "<init>",
                                          "(ZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;[L"
                                          PROBE_CLASS "$Requirement;)V");
        if (!caps_init) return nullptr;

        auto requirement_class = env->FindClass(PROBE_CLASS "$Requirement");
        if (!requirement_class) return nullptr;
        auto requirement_init = env->GetMethodID(requirement_class, "<init>",
                                                 "(Ljava/lang/String;Ljava/lang/String;ZZ)V");
        if (!requirement_init) return nullptr;
        auto count = static_cast<jsize>(report.requirements.size());
        auto requirements = env->NewObjectArray(count, requirement_class, nullptr);
        if (!requirements) return nullptr;

        for (jsize i = 0; i < count; ++i) {
            const auto &item = report.requirements[i];
            auto name = env->NewStringUTF(item.name);
            if (!name) return nullptr;
            auto kind = env->NewStringUTF(item.kind);
            if (!kind) return nullptr;
            auto entry = env->NewObject(requirement_class, requirement_init, name, kind,
                                        static_cast<jboolean>(item.required),
                                        static_cast<jboolean>(item.supported));
            if (!entry) return nullptr;
            env->SetObjectArrayElement(requirements, i, entry);
            if (env->ExceptionCheck()) return nullptr;
            env->DeleteLocalRef(entry);
            env->DeleteLocalRef(kind);
            env->DeleteLocalRef(name);
        }

        auto name = env->NewStringUTF(report.device.c_str());
        if (!name) return nullptr;
        auto api = env->NewStringUTF(report.api.c_str());
        if (!api) return nullptr;
        auto driver = env->NewStringUTF(report.driver.c_str());
        if (!driver) return nullptr;
        auto error = env->NewStringUTF(report.error.c_str());
        if (!error) return nullptr;
        return env->NewObject(caps_class, caps_init, static_cast<jboolean>(report.passed()),
                              name, api, driver, error, requirements);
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
