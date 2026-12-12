#pragma once

#include <vulkan/vulkan.h>

namespace vulkan_capabilities {
    template<typename T>
    struct Feature {
        const char *name;
        VkBool32 T::*field;
    };

    inline constexpr Feature<VkPhysicalDeviceFeatures> basic_features[] = {
            {"multiDrawIndirect",         &VkPhysicalDeviceFeatures::multiDrawIndirect},
            {"drawIndirectFirstInstance", &VkPhysicalDeviceFeatures::drawIndirectFirstInstance},
            {"samplerAnisotropy",         &VkPhysicalDeviceFeatures::samplerAnisotropy},
            {"fillModeNonSolid",          &VkPhysicalDeviceFeatures::fillModeNonSolid},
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
        const char *feature_name = nullptr;

        void *(*prepend)(ExtensionFeatures &, void *) = nullptr;

        VkBool32 (*read)(const ExtensionFeatures &) = nullptr;
    };

    template<auto query, auto field, VkStructureType type>
    constexpr DeviceExtension
    extension_feature(const char *name, const char *feature) {
        return {
                name, feature,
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
            extension_feature<&ExtensionFeatures::divisor,
                    &VkPhysicalDeviceVertexAttributeDivisorFeaturesEXT::vertexAttributeInstanceRateDivisor,
                    VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_EXT>(
                    VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME,
                    "vertexAttributeInstanceRateDivisor"),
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
                    VK_EXT_MULTI_DRAW_EXTENSION_NAME, "multiDraw (VK_EXT_multi_draw)"),
    };

}
