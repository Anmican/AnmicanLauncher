/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.vulkan.VulkanProbe

internal object MinecraftVulkanRequirements {
    // VulkanFeatureSets.REQUIRED_FEATURESET dropped both extensions and dynamicRendering here.
    private val relaxedRequirements = MinecraftVersion(26, 4, stage = MinecraftVersion.Stage.SNAPSHOT, number = 1)

    private val instanceExtensions = listOf("VK_KHR_surface", "VK_KHR_android_surface")
    private val deviceExtensions = listOf(
        "VK_KHR_swapchain",
        "VK_KHR_synchronization2",
        "VK_EXT_vertex_attribute_divisor",
    )
    private val deviceFeatures = listOf(
        "multiDrawIndirect", "drawIndirectFirstInstance", "samplerAnisotropy",
        "shaderDrawParameters", "timelineSemaphore", "hostQueryReset",
        "synchronization2", "vertexAttributeInstanceRateDivisor",
    )

    private data class Evaluation(
        val loaderMissing: List<String>,
        val deviceMissing: List<List<String>>,
    )

    private fun evaluate(version: MinecraftVersion, caps: VulkanProbe.Caps): Evaluation {
        val needsLegacyExtensions = version < relaxedRequirements
        val extensions = if (needsLegacyExtensions)
            deviceExtensions + listOf("VK_KHR_dynamic_rendering", "VK_KHR_push_descriptor")
        else deviceExtensions
        val features = if (needsLegacyExtensions) deviceFeatures + "dynamicRendering" else deviceFeatures

        val loaderMissing = buildList {
            if (!supports(caps.loaderApiVersion, 1)) add("Loader Vulkan API ≥ 1.1")
            addAll(instanceExtensions - caps.instanceExtensions.toSet())
        }

        val deviceMissing = caps.devices.map { device ->
            buildList {
                if (device.hasError) {
                    add(device.failure?.let { appString(R.string.device_read_failure, it.operation) } ?: device.error)
                } else {
                    if (!supports(device.apiVersion, 2)) add("Vulkan API ≥ 1.2")
                    if (!device.graphicsComputeQueue) add(appString(R.string.graphics_compute_queue))
                    addAll(extensions - device.extensions.toSet())
                    addAll(features - device.features.toSet())
                }
            }
        }
        return Evaluation(loaderMissing, deviceMissing)
    }

    fun highestCompatibleApiVersion(version: MinecraftVersion, caps: VulkanProbe.Caps): Int? {
        val evaluation = evaluate(version, caps)
        if (evaluation.loaderMissing.isNotEmpty()) return null
        return caps.devices.zip(evaluation.deviceMissing)
            .filter { (_, missing) -> missing.isEmpty() }
            .maxOfOrNull { (device, _) -> device.apiVersion }
    }

    fun check(version: MinecraftVersion, caps: VulkanProbe.Caps) {
        val (loaderMissing, deviceMissing) = evaluate(version, caps)
        check(loaderMissing.isEmpty() && deviceMissing.any { it.isEmpty() }) {
            buildString {
                append(appString(R.string.unsupported_driver, version.toString()))
                if (loaderMissing.isNotEmpty()) {
                    append(appString(R.string.missing_loader_prefix) + loaderMissing.joinToString(appString(R.string.list_separator)))
                }
                for ((device, missing) in caps.devices.zip(deviceMissing)) {
                    if (missing.isNotEmpty()) append("\n${device.name}: ${missing.joinToString(appString(R.string.list_separator))}")
                }
            }
        }
    }

    private fun supports(version: Int, minor: Int) =
        version ushr 29 == 0 && version >= ((1 shl 22) or (minor shl 12))
}
