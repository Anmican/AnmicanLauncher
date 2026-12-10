#pragma once

#include <vulkan/vulkan.h>

namespace vulkan_requirements {

    struct ApiRequirement {
        uint32_t version;
        const char *name;
    };

    inline constexpr ApiRequirement loader_api{VK_API_VERSION_1_1, "loader Vulkan >= 1.1"};
    inline constexpr ApiRequirement device_api{VK_API_VERSION_1_2, "物理设备 Vulkan >= 1.2"};
    inline constexpr VkQueueFlags queue_flags = VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT;

    struct InstanceExtension {
        const char *name;
        const char *dependency = nullptr;
    };

    inline constexpr InstanceExtension instance_extensions[] = {
            {VK_KHR_SURFACE_EXTENSION_NAME},
            {VK_KHR_ANDROID_SURFACE_EXTENSION_NAME, VK_KHR_SURFACE_EXTENSION_NAME},
    };

    template<typename T>
    struct Feature {
        const char *name;
        VkBool32 T::*field;
        bool required = true;
    };

    inline constexpr Feature<VkPhysicalDeviceFeatures> basic_features[] = {
            {"multiDrawIndirect",         &VkPhysicalDeviceFeatures::multiDrawIndirect},
            {"drawIndirectFirstInstance", &VkPhysicalDeviceFeatures::drawIndirectFirstInstance},
            {"samplerAnisotropy",         &VkPhysicalDeviceFeatures::samplerAnisotropy},
            {"fillModeNonSolid",          &VkPhysicalDeviceFeatures::fillModeNonSolid, false},
    };

    inline constexpr Feature<VkPhysicalDeviceVulkan11Features> core11_features[] = {
            {"shaderDrawParameters", &VkPhysicalDeviceVulkan11Features::shaderDrawParameters},
    };

    inline constexpr Feature<VkPhysicalDeviceVulkan12Features> core12_features[] = {
            {"timelineSemaphore", &VkPhysicalDeviceVulkan12Features::timelineSemaphore},
            {"hostQueryReset",    &VkPhysicalDeviceVulkan12Features::hostQueryReset},
    };

    struct ExtensionFeatures {
        VkPhysicalDeviceVertexAttributeDivisorFeaturesEXT divisor{};
        VkPhysicalDeviceDynamicRenderingFeaturesKHR rendering{};
        VkPhysicalDeviceSynchronization2FeaturesKHR sync2{};
        VkPhysicalDeviceMultiDrawFeaturesEXT multi_draw{};
    };

    struct DeviceExtension {
        const char *name;
        bool required = true;
        const char *feature_name = nullptr;

        void *(*prepend)(ExtensionFeatures &, void *) = nullptr;

        VkBool32 (*read)(const ExtensionFeatures &) = nullptr;
    };

    template<auto query, auto field, VkStructureType type>
    constexpr DeviceExtension
    extension_feature(const char *name, const char *feature, bool required = true) {
        return {
                name, required, feature,
                [](ExtensionFeatures &features, void *next) -> void * {
                    auto &structure = features.*query;
                    structure.sType = type;
                    structure.pNext = next;
                    return &structure;
                },
                [](const ExtensionFeatures &features) { return (features.*query).*field; },
        };
    }

    inline constexpr DeviceExtension device_extensions[] = {
            {VK_KHR_SWAPCHAIN_EXTENSION_NAME},
            extension_feature<&ExtensionFeatures::divisor,
                    &VkPhysicalDeviceVertexAttributeDivisorFeaturesEXT::vertexAttributeInstanceRateDivisor,
                    VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_EXT>(
                    VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME,
                    "vertexAttributeInstanceRateDivisor"),
            {VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME},
            extension_feature<&ExtensionFeatures::rendering,
                    &VkPhysicalDeviceDynamicRenderingFeaturesKHR::dynamicRendering,
                    VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES_KHR>(
                    VK_KHR_DYNAMIC_RENDERING_EXTENSION_NAME, "dynamicRendering"),
            extension_feature<&ExtensionFeatures::sync2,
                    &VkPhysicalDeviceSynchronization2FeaturesKHR::synchronization2,
                    VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES_KHR>(
                    VK_KHR_SYNCHRONIZATION_2_EXTENSION_NAME, "synchronization2"),
            extension_feature<&ExtensionFeatures::multi_draw,
                    &VkPhysicalDeviceMultiDrawFeaturesEXT::multiDraw,
                    VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_MULTI_DRAW_FEATURES_EXT>(
                    VK_EXT_MULTI_DRAW_EXTENSION_NAME, "multiDraw (VK_EXT_multi_draw)", false),
    };

}
