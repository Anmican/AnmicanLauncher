#include "vulkan_dispatch.h"

#include <dlfcn.h>
#include <vulkan/vulkan.h>

#include <atomic>
#include <cstring>


static std::atomic<bool> dispatch_ready{false};
static PFN_vkGetInstanceProcAddr driver_gipa;
static std::atomic<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR> driver_surface_caps{nullptr};
static std::atomic<PFN_vkGetPhysicalDeviceSurfaceCapabilities2KHR> driver_surface_caps2{nullptr};

// 防止游戏渲染旋转导致拉伸
static void use_compositor_rotation(VkSurfaceCapabilitiesKHR *caps) {
    // Minecraft's Vulkan backend renders an unrotated image. Let Android's
    // compositor apply display rotation instead of accepting pre-rotated images.
    // Only request IDENTITY where the driver explicitly supports that transform.
    if (caps->supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)
        caps->currentTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
}

static VKAPI_ATTR VkResult VKAPI_CALL game_surface_caps(VkPhysicalDevice physical,
                                                        VkSurfaceKHR surface,
                                                        VkSurfaceCapabilitiesKHR *caps) {
    VkResult result = driver_surface_caps.load()(physical, surface, caps);
    if (result == VK_SUCCESS) use_compositor_rotation(caps);
    return result;
}

static VKAPI_ATTR VkResult VKAPI_CALL game_surface_caps2(VkPhysicalDevice physical,
                                                         const VkPhysicalDeviceSurfaceInfo2KHR *info,
                                                         VkSurfaceCapabilities2KHR *caps) {
    VkResult result = driver_surface_caps2.load()(physical, info, caps);
    if (result == VK_SUCCESS) use_compositor_rotation(&caps->surfaceCapabilities);
    return result;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL
vkGetInstanceProcAddr(VkInstance instance, const char *name) {
    if (!dispatch_ready.load()) return nullptr;
    PFN_vkVoidFunction function = driver_gipa(instance, name);
    if (function == nullptr) return nullptr;
    if (std::strcmp(name, "vkGetInstanceProcAddr") == 0)
        return reinterpret_cast<PFN_vkVoidFunction>(vkGetInstanceProcAddr);
    if (std::strcmp(name, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR") == 0) {
        driver_surface_caps.store(
                reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(function));
        return reinterpret_cast<PFN_vkVoidFunction>(game_surface_caps);
    }
    if (std::strcmp(name, "vkGetPhysicalDeviceSurfaceCapabilities2KHR") == 0) {
        driver_surface_caps2.store(
                reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilities2KHR>(function));
        return reinterpret_cast<PFN_vkVoidFunction>(game_surface_caps2);
    }
    return function;
}

bool bind_vulkan_proc_addr(void *loader_handle) {
    const auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
            dlsym(loader_handle, "vkGetInstanceProcAddr"));
    if (!gipa) return false;
    driver_gipa = gipa;
    dispatch_ready.store(true);
    return true;
}
